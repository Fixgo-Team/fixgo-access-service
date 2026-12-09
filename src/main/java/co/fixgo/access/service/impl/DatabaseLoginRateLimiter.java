package co.fixgo.access.service.impl;

import co.fixgo.access.exception.TooManyAttemptsException;
import co.fixgo.access.model.LoginIpHit;
import co.fixgo.access.policy.LoginRateLimitPolicy;
import co.fixgo.access.repository.LoginIpHitRepository;
import co.fixgo.access.service.LoginRateLimiter;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Counter in {@code fixgo_access} (RNF-18, no Redis). Each attempt is first written and committed, and only then
 * counted, so every admitted attempt sees the ones admitted before it: instances running at once can never let
 * more than the limit through, without locks. In a burst they may refuse more than strictly needed. A refused
 * attempt is removed again, so insisting does not extend the block.
 */
@Service
public class DatabaseLoginRateLimiter implements LoginRateLimiter {

    static final String UNKNOWN_IP = "unknown";

    private final LoginIpHitRepository hits;
    private final LoginRateLimitPolicy policy;
    private final Clock clock;

    public DatabaseLoginRateLimiter(LoginIpHitRepository hits, LoginRateLimitPolicy policy, Clock clock) {
        this.hits = hits;
        this.policy = policy;
        this.clock = clock;
    }

    /**
     * Each statement commits on its own: the write must be visible to the others before the count. Not annotated
     * with a suspending propagation on purpose, which would hold one connection while asking for the next and
     * exhaust the pool in a burst.
     */
    @Override
    public void acquire(String ip) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("The login limit must be checked outside any transaction");
        }
        String key = ip == null || ip.isBlank() ? UNKNOWN_IP : ip;
        Instant now = clock.instant();
        Instant since = policy.windowStart(now);
        hits.purge(key, since);
        LoginIpHit hit = hits.saveAndFlush(new LoginIpHit(key, now));
        if (!policy.allows(hits.countByIpAndCreatedAtAfter(key, since))) {
            hits.delete(hit);
            throw new TooManyAttemptsException();
        }
    }
}
