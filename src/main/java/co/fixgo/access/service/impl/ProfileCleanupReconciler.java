package co.fixgo.access.service.impl;

import co.fixgo.access.client.ClientProfileGateway;
import co.fixgo.access.client.ClientProfileGateway.DeleteResult;
import co.fixgo.access.config.ProfileCleanupProperties;
import co.fixgo.access.exception.ExternalServiceException;
import co.fixgo.access.model.CleanupStatus;
import co.fixgo.access.model.PendingProfileCleanup;
import co.fixgo.access.repository.AccountRepository;
import co.fixgo.access.repository.PendingProfileCleanupRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Safety net for the profiles that the registration could not delete: retries the idempotent delete from the
 * durable queue until it is settled. A 404 settles an entry only after a grace period since the failed
 * registration (a late create may still commit), and an entry whose account does exist is never deleted.
 * Run by {@link ProfileCleanupScheduler}, one instance at a time.
 */
@Service
public class ProfileCleanupReconciler {

    private static final Logger log = LoggerFactory.getLogger(ProfileCleanupReconciler.class);

    private final PendingProfileCleanupRepository queue;
    private final AccountRepository accounts;
    private final ClientProfileGateway gateway;
    private final ProfileCleanupProperties properties;
    private final Clock clock;

    public ProfileCleanupReconciler(PendingProfileCleanupRepository queue, AccountRepository accounts,
                                    ClientProfileGateway gateway, ProfileCleanupProperties properties, Clock clock) {
        this.queue = queue;
        this.accounts = accounts;
        this.gateway = gateway;
        this.properties = properties;
        this.clock = clock;
    }

    /** Processes the entries that are due and returns how many it looked at. */
    public int runOnce() {
        Instant now = clock.instant();
        List<PendingProfileCleanup> due =
            queue.findTop50ByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAtAsc(CleanupStatus.PENDING, now);
        for (PendingProfileCleanup entry : due) {
            try {
                process(entry, now);
            } catch (RuntimeException e) {
                log.error("Reconciliation of the profile of account {} failed: {}", entry.getAccountId(),
                    e.getClass().getSimpleName());
            }
        }
        return due.size();
    }

    private void process(PendingProfileCleanup entry, Instant now) {
        long accountId = entry.getAccountId();
        if (accounts.existsById(accountId)) {
            log.warn("Account {} exists: its profile is not deleted and the cleanup entry is closed", accountId);
            entry.markDone();
            queue.save(entry);
            return;
        }
        DeleteResult result;
        try {
            result = gateway.deleteProfile(accountId);
        } catch (ExternalServiceException e) {
            failed(entry, now);
            return;
        }
        if (result == DeleteResult.DELETED) {
            entry.markDone();
        } else {
            Instant settledAfter = entry.getCreatedAt().plus(properties.notFoundGrace());
            if (now.isBefore(settledAfter)) {
                entry.waitUntil(settledAfter);
            } else {
                entry.markDone();
            }
        }
        queue.save(entry);
    }

    private void failed(PendingProfileCleanup entry, Instant now) {
        if (entry.getAttempts() + 1 >= properties.maxAttempts()) {
            entry.needsReview();
            log.error("Profile of account {} could not be deleted after {} attempts: needs manual review",
                entry.getAccountId(), entry.getAttempts());
        } else {
            entry.failedAttempt(now.plus(backoff(entry.getAttempts())));
        }
        queue.save(entry);
    }

    /** base * 2^attempts, capped. */
    private Duration backoff(int attempts) {
        Duration delay = properties.baseBackoff();
        for (int i = 0; i < attempts && delay.compareTo(properties.maxBackoff()) < 0; i++) {
            delay = delay.multipliedBy(2);
        }
        return delay.compareTo(properties.maxBackoff()) > 0 ? properties.maxBackoff() : delay;
    }
}
