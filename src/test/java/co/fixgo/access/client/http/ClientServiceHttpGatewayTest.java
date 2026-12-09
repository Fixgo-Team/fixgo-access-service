package co.fixgo.access.client.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import co.fixgo.access.client.ClientProfileGateway.NewClientProfile;
import co.fixgo.access.config.InternalKeyProperties;
import co.fixgo.access.exception.ConflictException;
import co.fixgo.access.client.ClientProfileGateway.DeleteResult;
import co.fixgo.access.exception.ExternalServiceException;
import co.fixgo.access.exception.ExternalServiceOutcomeUnknownException;
import java.io.IOException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ClientServiceHttpGatewayTest {

    private static final String KEY = "test-internal-key";
    private static final NewClientProfile PROFILE = new NewClientProfile(7L, "Ana Perez", "3000000000");

    private MockRestServiceServer server;
    private ClientServiceHttpGateway gateway;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://client-service");
        server = MockRestServiceServer.bindTo(builder).build();
        gateway = new ClientServiceHttpGateway(builder.build(), new InternalKeyProperties(KEY));
    }

    @Test
    void createsTheProfileSendingTheInternalKeyAndTheExpectedBody() {
        server.expect(requestTo("http://client-service/internal/clients"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header(InternalKeyProperties.HEADER, KEY))
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.accountId").value(7))
            .andExpect(jsonPath("$.fullName").value("Ana Perez"))
            .andExpect(jsonPath("$.phone").value("3000000000"))
            .andRespond(withStatus(HttpStatus.CREATED));

        gateway.createProfile(PROFILE);
        server.verify();
    }

    @Test
    void anExistingProfileIsAConflict() {
        server.expect(requestTo("http://client-service/internal/clients")).andRespond(withStatus(HttpStatus.CONFLICT));
        assertThatThrownBy(() -> gateway.createProfile(PROFILE)).isInstanceOf(ConflictException.class);
    }

    @Test
    void otherStatusesAndNetworkErrorsBecomeAControlledFailure() {
        server.expect(requestTo("http://client-service/internal/clients"))
            .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR).body("boom 3000000000"));
        assertThatThrownBy(() -> gateway.createProfile(PROFILE))
            .isInstanceOf(ExternalServiceException.class)
            .isNotInstanceOf(ExternalServiceOutcomeUnknownException.class)
            .hasMessageNotContaining("3000000000");

        server.reset();
        server.expect(requestTo("http://client-service/internal/clients")).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        assertThatThrownBy(() -> gateway.createProfile(PROFILE)).isInstanceOf(ExternalServiceException.class);

        server.reset();
        server.expect(requestTo("http://client-service/internal/clients"))
            .andRespond(withException(new IOException("connection reset")));
        assertThatThrownBy(() -> gateway.createProfile(PROFILE))
            .as("no answer: the profile may still be created later")
            .isInstanceOf(ExternalServiceOutcomeUnknownException.class);
    }

    @Test
    void deletesTheProfileAndReportsAMissingOneApart() {
        server.expect(requestTo("http://client-service/internal/clients/7"))
            .andExpect(method(HttpMethod.DELETE))
            .andExpect(header(InternalKeyProperties.HEADER, KEY))
            .andRespond(withStatus(HttpStatus.NO_CONTENT));
        assertThat(gateway.deleteProfile(7L)).isEqualTo(DeleteResult.DELETED);
        server.verify();

        server.reset();
        server.expect(requestTo("http://client-service/internal/clients/7")).andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThat(gateway.deleteProfile(7L)).isEqualTo(DeleteResult.NOT_FOUND);
    }

    @Test
    void aFailedDeletionIsReportedSoTheCallerCanLogIt() {
        server.expect(requestTo("http://client-service/internal/clients/7"))
            .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        assertThatThrownBy(() -> gateway.deleteProfile(7L)).isInstanceOf(ExternalServiceException.class);

        server.reset();
        server.expect(requestTo("http://client-service/internal/clients/7"))
            .andRespond(withException(new IOException("down")));
        assertThatThrownBy(() -> gateway.deleteProfile(7L)).isInstanceOf(ExternalServiceException.class);
    }

    @Test
    void theGatewayRefusesToStartWithoutTheKeyAndTheBodyHidesThePhone() {
        assertThatThrownBy(() -> new ClientServiceHttpGateway(RestClient.create(), new InternalKeyProperties(null)))
            .isInstanceOf(IllegalStateException.class);
        assertThat(new ClientServiceHttpGateway.CreateClientBody(7L, "Ana", "3000000000").toString())
            .doesNotContain("3000000000");
    }
}
