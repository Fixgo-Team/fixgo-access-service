package co.fixgo.access.service.impl;

import co.fixgo.access.client.ClientProfileGateway;
import co.fixgo.access.client.ClientProfileGateway.DeleteResult;
import co.fixgo.access.config.ProfileCleanupProperties;
import co.fixgo.access.exception.ExternalServiceException;
import co.fixgo.access.service.ProfileCleanup;
import co.fixgo.access.service.ProfileCleanupQueue;
import co.fixgo.access.service.Sleeper;
import java.time.Duration;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Deletes the client profile of a registration that is being undone. The delete is idempotent, so it can be
 * repeated. When the creation got no answer (timeout), the create may still commit after our first delete, which
 * would then see 404: in that case a 404 is "unknown" and the delete is retried once after a short wait. A delete
 * that fails is not retried here (client-service is not answering and the user is waiting). What cannot be
 * settled is queued for the periodic reconciliation. Logs carry only the account id and exception types.
 */
@Service
public class ClientProfileCleaner implements ProfileCleanup {

    private static final Logger log = LoggerFactory.getLogger(ClientProfileCleaner.class);

    private final ClientProfileGateway gateway;
    private final ProfileCleanupQueue queue;
    private final ProfileCleanupProperties properties;
    private final Sleeper sleeper;

    public ClientProfileCleaner(ClientProfileGateway gateway, ProfileCleanupQueue queue,
                                ProfileCleanupProperties properties, Sleeper sleeper) {
        this.gateway = gateway;
        this.queue = queue;
        this.properties = properties;
        this.sleeper = sleeper;
    }

    @Override
    public void undo(long accountId, boolean creationOutcomeUnknown) {
        Optional<DeleteResult> result = delete(accountId);
        if (creationOutcomeUnknown) {
            result = retryWhileNotFound(accountId, result);
        }
        boolean settled = result.isPresent() && (result.get() == DeleteResult.DELETED || !creationOutcomeUnknown);
        if (settled) {
            return;
        }
        log.warn("Client profile of account {} not settled in this request: queued for reconciliation", accountId);
        queue.enqueue(accountId);
        throw new ExternalServiceException("The client profile could not be removed yet");
    }

    /** Only a 404 is worth waiting for: the late create may commit in the meantime. */
    private Optional<DeleteResult> retryWhileNotFound(long accountId, Optional<DeleteResult> first) {
        Optional<DeleteResult> result = first;
        for (Duration delay : properties.retryDelays()) {
            if (result.isEmpty() || result.get() != DeleteResult.NOT_FOUND) {
                break;
            }
            try {
                sleeper.sleep(delay);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            result = delete(accountId);
        }
        return result;
    }

    /** One delete call; empty if client-service failed or did not answer. */
    private Optional<DeleteResult> delete(long accountId) {
        try {
            return Optional.of(gateway.deleteProfile(accountId));
        } catch (ExternalServiceException e) {
            log.warn("Profile delete failed for account {}: {}", accountId, e.getClass().getSimpleName());
            return Optional.empty();
        }
    }
}
