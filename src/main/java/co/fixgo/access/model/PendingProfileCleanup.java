package co.fixgo.access.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * A client profile that a failed registration may have left in client-service. There is no account behind it
 * (that row was deleted), so this table has no foreign key. Deadlines live here, not in memory, so a restart or a
 * second instance loses nothing. Holds only ids, counters and instants: no personal data.
 */
@Entity
@Table(name = "pending_profile_cleanups")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PendingProfileCleanup {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false, updatable = false)
    private Long accountId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CleanupStatus status = CleanupStatus.PENDING;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public PendingProfileCleanup(long accountId, Instant createdAt, Instant nextAttemptAt) {
        this.accountId = accountId;
        this.createdAt = createdAt;
        this.nextAttemptAt = nextAttemptAt;
    }

    public void markDone() {
        status = CleanupStatus.DONE;
    }

    /** Failed attempt: counts it and schedules the next one. */
    public void failedAttempt(Instant next) {
        attempts++;
        nextAttemptAt = next;
    }

    /** Nothing to count (for example a 404 inside the grace period): just wait until {@code next}. */
    public void waitUntil(Instant next) {
        nextAttemptAt = next;
    }

    public void needsReview() {
        attempts++;
        status = CleanupStatus.NEEDS_REVIEW;
    }
}
