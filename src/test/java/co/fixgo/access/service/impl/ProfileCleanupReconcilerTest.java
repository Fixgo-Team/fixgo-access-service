package co.fixgo.access.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProfileCleanupReconcilerTest {

    private static final Instant NOW = Instant.parse("2026-12-06T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private final PendingProfileCleanupRepository queue = mock(PendingProfileCleanupRepository.class);
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final ClientProfileGateway gateway = mock(ClientProfileGateway.class);
    private final ProfileCleanupProperties properties = new ProfileCleanupProperties(
        List.of(Duration.ofSeconds(1)), Duration.ofMinutes(10), 3, Duration.ofMinutes(1), Duration.ofMinutes(5),
        Duration.ofMinutes(1), true);
    private final ProfileCleanupReconciler reconciler =
        new ProfileCleanupReconciler(queue, accounts, gateway, properties, CLOCK);

    private PendingProfileCleanup due(long accountId, Duration age) {
        PendingProfileCleanup entry = new PendingProfileCleanup(accountId, NOW.minus(age), NOW.minusSeconds(1));
        when(queue.findTop50ByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAtAsc(CleanupStatus.PENDING, NOW))
            .thenReturn(List.of(entry));
        return entry;
    }

    @Test
    void aDeletedProfileClosesTheEntry() {
        PendingProfileCleanup entry = due(7L, Duration.ofMinutes(2));
        when(gateway.deleteProfile(7L)).thenReturn(DeleteResult.DELETED);

        assertThat(reconciler.runOnce()).isEqualTo(1);

        assertThat(entry.getStatus()).isEqualTo(CleanupStatus.DONE);
        verify(queue).save(entry);
    }

    @Test
    void notFoundInsideTheGracePeriodWaitsWithoutCountingAnAttempt() {
        PendingProfileCleanup entry = due(7L, Duration.ofMinutes(2));
        when(gateway.deleteProfile(7L)).thenReturn(DeleteResult.NOT_FOUND);

        reconciler.runOnce();

        assertThat(entry.getStatus()).isEqualTo(CleanupStatus.PENDING);
        assertThat(entry.getAttempts()).isZero();
        assertThat(entry.getNextAttemptAt()).isEqualTo(entry.getCreatedAt().plus(Duration.ofMinutes(10)));
    }

    @Test
    void notFoundAfterTheGracePeriodClosesTheEntry() {
        PendingProfileCleanup entry = due(7L, Duration.ofMinutes(11));
        when(gateway.deleteProfile(7L)).thenReturn(DeleteResult.NOT_FOUND);

        reconciler.runOnce();

        assertThat(entry.getStatus()).isEqualTo(CleanupStatus.DONE);
    }

    @Test
    void aFailureCountsAnAttemptAndBacksOffExponentiallyWithACap() {
        PendingProfileCleanup entry = due(7L, Duration.ofMinutes(2));
        when(gateway.deleteProfile(7L)).thenThrow(new ExternalServiceException("down"));

        reconciler.runOnce();
        assertThat(entry.getAttempts()).isEqualTo(1);
        assertThat(entry.getNextAttemptAt()).isEqualTo(NOW.plus(Duration.ofMinutes(1)));

        reconciler.runOnce();
        assertThat(entry.getAttempts()).isEqualTo(2);
        assertThat(entry.getNextAttemptAt()).isEqualTo(NOW.plus(Duration.ofMinutes(2)));
        assertThat(entry.getStatus()).isEqualTo(CleanupStatus.PENDING);
    }

    @Test
    void theBackoffNeverPassesTheCap() {
        PendingProfileCleanup entry = due(7L, Duration.ofMinutes(2));
        ProfileCleanupProperties wide = new ProfileCleanupProperties(List.of(), Duration.ofMinutes(10), 50,
            Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(1), true);
        ProfileCleanupReconciler capped = new ProfileCleanupReconciler(queue, accounts, gateway, wide, CLOCK);
        when(gateway.deleteProfile(7L)).thenThrow(new ExternalServiceException("down"));

        for (int i = 0; i < 6; i++) {
            capped.runOnce();
        }

        assertThat(entry.getNextAttemptAt()).isEqualTo(NOW.plus(Duration.ofMinutes(5)));
    }

    @Test
    void afterTheMaximumAttemptsTheEntryNeedsReview() {
        PendingProfileCleanup entry = due(7L, Duration.ofMinutes(2));
        when(gateway.deleteProfile(7L)).thenThrow(new ExternalServiceException("down"));

        reconciler.runOnce();
        reconciler.runOnce();
        reconciler.runOnce();

        assertThat(entry.getStatus()).isEqualTo(CleanupStatus.NEEDS_REVIEW);
        assertThat(entry.getAttempts()).isEqualTo(3);
    }

    @Test
    void aProfileWhoseAccountExistsIsNeverDeleted() {
        PendingProfileCleanup entry = due(7L, Duration.ofMinutes(2));
        when(accounts.existsById(7L)).thenReturn(true);

        reconciler.runOnce();

        verify(gateway, never()).deleteProfile(anyLong());
        assertThat(entry.getStatus()).isEqualTo(CleanupStatus.DONE);
    }

    @Test
    void anUnexpectedErrorInOneEntryDoesNotStopTheRun() {
        PendingProfileCleanup bad = new PendingProfileCleanup(1L, NOW.minusSeconds(100), NOW.minusSeconds(1));
        PendingProfileCleanup good = new PendingProfileCleanup(2L, NOW.minusSeconds(100), NOW.minusSeconds(1));
        when(queue.findTop50ByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAtAsc(CleanupStatus.PENDING, NOW))
            .thenReturn(List.of(bad, good));
        when(gateway.deleteProfile(1L)).thenThrow(new IllegalStateException("boom"));
        when(gateway.deleteProfile(2L)).thenReturn(DeleteResult.DELETED);

        assertThat(reconciler.runOnce()).isEqualTo(2);

        assertThat(good.getStatus()).isEqualTo(CleanupStatus.DONE);
        verify(queue, never()).save(bad);
    }

    @Test
    void nothingDueDoesNothing() {
        when(queue.findTop50ByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAtAsc(any(), any()))
            .thenReturn(List.of());

        assertThat(reconciler.runOnce()).isZero();
        verify(gateway, never()).deleteProfile(anyLong());
    }
}
