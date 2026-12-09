package co.fixgo.access.client.http;

import co.fixgo.access.client.ClientProfileGateway;
import co.fixgo.access.config.InternalKeyProperties;
import co.fixgo.access.exception.ConflictException;
import co.fixgo.access.exception.ExternalServiceException;
import co.fixgo.access.exception.ExternalServiceOutcomeUnknownException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * HTTP adapter to client-service. Any failure that is not a plain "already exists" becomes a controlled
 * ExternalServiceException (503) so the registration can be compensated. Response bodies are never logged.
 */
public class ClientServiceHttpGateway implements ClientProfileGateway {

    private static final Logger log = LoggerFactory.getLogger(ClientServiceHttpGateway.class);

    private final RestClient restClient;
    private final String internalKey;

    public ClientServiceHttpGateway(RestClient restClient, InternalKeyProperties internalKey) {
        this.restClient = restClient;
        this.internalKey = internalKey.requireKey();
    }

    @Override
    public void createProfile(NewClientProfile profile) {
        HttpStatusCode status;
        try {
            status = restClient.post()
                .uri("/internal/clients")
                .header(InternalKeyProperties.HEADER, internalKey)
                .body(new CreateClientBody(profile.accountId(), profile.fullName(), profile.phone()))
                .exchange((request, response) -> response.getStatusCode());
        } catch (RestClientException | IllegalStateException e) {
            // No answer: the profile may still be created on the other side (RNF-12 timeouts).
            log.warn("client-service call failed: {}", e.getClass().getSimpleName());
            throw new ExternalServiceOutcomeUnknownException("client-service is unavailable");
        }
        if (status.is2xxSuccessful()) {
            return;
        }
        if (status.value() == 409) {
            throw new ConflictException("The account already has a client profile");
        }
        log.warn("client-service rejected the profile creation with status {}", status.value());
        throw new ExternalServiceException("client-service is unavailable");
    }

    @Override
    public DeleteResult deleteProfile(long accountId) {
        HttpStatusCode status;
        try {
            status = restClient.delete()
                .uri("/internal/clients/{accountId}", accountId)
                .header(InternalKeyProperties.HEADER, internalKey)
                .exchange((request, response) -> response.getStatusCode());
        } catch (RestClientException | IllegalStateException e) {
            log.warn("client-service call failed: {}", e.getClass().getSimpleName());
            throw new ExternalServiceException("client-service is unavailable");
        }
        if (status.is2xxSuccessful()) {
            return DeleteResult.DELETED;
        }
        if (status.value() == 404) {
            return DeleteResult.NOT_FOUND;
        }
        log.warn("client-service rejected the profile deletion with status {}", status.value());
        throw new ExternalServiceException("client-service is unavailable");
    }

    /** phone is personal data: excluded from toString(). */
    record CreateClientBody(long accountId, String fullName, String phone) {

        @Override
        public String toString() {
            return "CreateClientBody[accountId=" + accountId + "]";
        }
    }
}
