package co.fixgo.access.service.impl;

import co.fixgo.access.client.ClientProfileGateway;
import co.fixgo.access.client.ClientProfileGateway.DeleteResult;
import co.fixgo.access.config.ProfileCleanupProperties;
import co.fixgo.access.exception.ExternalServiceException;
import co.fixgo.access.service.ProfileCleanup;
import co.fixgo.access.service.ProfileCleanupQueue;
import co.fixgo.access.service.Sleeper;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Deletes the client profile of a registration that is being undone. The delete is idempotent, so it can be
 * repeated. When the creation got no answer (timeout), the create may still commit after our first delete, which
 * would then see 404: in that case a 404 is "unknown" and the delete is retried a few times. What cannot be
 * settled here is queued for the periodic reconciliation. Logs carry only the account id and exception types.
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
        List<Duration> delays = creationOutcomeUnknown ? properties.retryDelays() : List.of();
        for (int attempt = 0; ; attempt++) {
            if (settled(accountId, creationOutcomeUnknown)) {
                return;
            }
            if (attempt >= delays.size()) {
                break;
            }
            try {
                sleeper.sleep(delays.get(attempt));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        log.warn("Client profile of account {} not settled in this request: queued for reconciliation", accountId);
        queue.enqueue(accountId);
        throw new ExternalServiceException("The client profile could not be removed yet");
    }

    /** One delete call: true if the profile is certainly gone or certainly was never going to exist. */
    private boolean settled(long accountId, boolean creationOutcomeUnknown) {
        try {
            DeleteResult result = gateway.deleteProfile(accountId);
            return result == DeleteResult.DELETED || !creationOutcomeUnknown;
        } catch (ExternalServiceException e) {
            log.warn("Profile delete failed for account {}: {}", accountId, e.getClass().getSimpleName());
            return false;
        }
    }
}
