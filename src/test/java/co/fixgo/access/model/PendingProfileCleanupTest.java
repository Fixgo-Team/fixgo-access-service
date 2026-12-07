package co.fixgo.access.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class PendingProfileCleanupTest {

    private static final Instant T0 = Instant.parse("2026-12-06T12:00:00Z");

    @Test
    void startsPendingWithNoAttempts() {
        PendingProfileCleanup e = new PendingProfileCleanup(7L, T0, T0.plusSeconds(60));
        assertThat(e.getStatus()).isEqualTo(CleanupStatus.PENDING);
        assertThat(e.getAttempts()).isZero();
        assertThat(e.getAccountId()).isEqualTo(7L);
        assertThat(e.getCreatedAt()).isEqualTo(T0);
        assertThat(e.getNextAttemptAt()).isEqualTo(T0.plusSeconds(60));
    }

    @Test
    void transitions() {
        PendingProfileCleanup e = new PendingProfileCleanup(7L, T0, T0);
        e.waitUntil(T0.plusSeconds(5));
        assertThat(e.getAttempts()).isZero();
        e.failedAttempt(T0.plusSeconds(10));
        assertThat(e.getAttempts()).isOne();
        assertThat(e.getNextAttemptAt()).isEqualTo(T0.plusSeconds(10));
        e.needsReview();
        assertThat(e.getStatus()).isEqualTo(CleanupStatus.NEEDS_REVIEW);
        assertThat(e.getAttempts()).isEqualTo(2);
        e.markDone();
        assertThat(e.getStatus()).isEqualTo(CleanupStatus.DONE);
    }
}
