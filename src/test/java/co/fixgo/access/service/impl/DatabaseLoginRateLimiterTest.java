package co.fixgo.access.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.fixgo.access.exception.TooManyAttemptsException;
import co.fixgo.access.model.LoginIpHit;
import co.fixgo.access.policy.LoginRateLimitPolicy;
import co.fixgo.access.repository.LoginIpHitRepository;
import co.fixgo.access.service.LoginRateLimiter;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Against the real MySQL (development database). Not transactional on purpose: the limit relies on committed
 * rows. Each test uses its own made-up IP.
 */
@SpringBootTest
class DatabaseLoginRateLimiterTest {

    @Autowired LoginRateLimiter limiter;
    @Autowired LoginIpHitRepository hits;
    @Autowired LoginRateLimitPolicy policy;
    @Autowired PlatformTransactionManager transactions;

    private static String ip() {
        return "t-" + UUID.randomUUID().toString().substring(0, 18);
    }

    private long counted(String ip) {
        return hits.countByIpAndCreatedAtAfter(ip, Instant.EPOCH);
    }

    @Test
    void theEleventhAttemptFromAnIpIsRefusedAndNotCounted() {
        String ip = ip();
        for (int i = 0; i < 10; i++) {
            limiter.acquire(ip);
        }

        assertThatThrownBy(() -> limiter.acquire(ip)).isInstanceOf(TooManyAttemptsException.class);
        assertThatThrownBy(() -> limiter.acquire(ip)).isInstanceOf(TooManyAttemptsException.class);

        assertThat(counted(ip)).isEqualTo(10);
        limiter.acquire(ip()); // another IP is not affected
    }

    @Test
    void attemptsOlderThanTheWindowNoLongerCountAndArePurged() {
        String ip = ip();
        Instant old = Instant.now().minus(Duration.ofMinutes(6));
        for (int i = 0; i < 10; i++) {
            hits.save(new LoginIpHit(ip, old));
        }

        limiter.acquire(ip);

        assertThat(counted(ip)).isEqualTo(1);
    }

    @Test
    void theWindowMovesWithTheClock() {
        String ip = ip();
        for (int i = 0; i < 10; i++) {
            limiter.acquire(ip);
        }
        Clock later = Clock.offset(Clock.systemUTC(), Duration.ofMinutes(5).plusSeconds(1));

        new DatabaseLoginRateLimiter(hits, policy, later).acquire(ip);

        assertThat(counted(ip)).isEqualTo(1);
    }

    @Test
    void aMissingIpSharesOneCounterInsteadOfSkippingTheLimit() {
        hits.purge(DatabaseLoginRateLimiter.UNKNOWN_IP, Instant.now().plusSeconds(60));

        limiter.acquire(null);
        limiter.acquire("  ");

        assertThat(counted(DatabaseLoginRateLimiter.UNKNOWN_IP)).isEqualTo(2);
    }

    @Test
    void itRefusesToRunInsideATransaction() {
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(s -> limiter.acquire(ip())))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void purgingDoesNotWaitForAnAttemptThatIsStillInTheWindow() {
        String ip = ip();
        Instant now = Instant.now();
        hits.save(new LoginIpHit(ip, now.minus(Duration.ofMinutes(6))));
        LoginIpHit live = hits.save(new LoginIpHit(ip, now));
        ExecutorService other = Executors.newSingleThreadExecutor();
        try {
            // The live row stays locked, as while a refused attempt is being removed.
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                hits.delete(live);
                hits.flush();
                Future<?> purge = other.submit(() -> hits.purge(ip, policy.windowStart(now)));
                assertThatCode(() -> purge.get(5, TimeUnit.SECONDS)).doesNotThrowAnyException();
            });
        } finally {
            other.shutdownNow();
        }

        assertThat(counted(ip)).isZero();
    }

    @Test
    void simultaneousAttemptsNeverPassTheLimit() throws Exception {
        String ip = ip();
        int threads = 30;
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    go.await();
                    try {
                        limiter.acquire(ip);
                        return true;
                    } catch (TooManyAttemptsException e) {
                        return false;
                    }
                }));
            }
            go.countDown();
            int admitted = 0;
            for (Future<Boolean> result : results) {
                admitted += result.get() ? 1 : 0;
            }

            assertThat(admitted).isLessThanOrEqualTo(10);
            assertThat(counted(ip)).isEqualTo(admitted);
        } finally {
            pool.shutdownNow();
        }
    }
}
