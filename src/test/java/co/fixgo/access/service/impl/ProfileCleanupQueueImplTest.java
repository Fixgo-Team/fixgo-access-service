package co.fixgo.access.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.fixgo.access.config.ProfileCleanupProperties;
import co.fixgo.access.model.CleanupStatus;
import co.fixgo.access.model.PendingProfileCleanup;
import co.fixgo.access.repository.PendingProfileCleanupRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;

class ProfileCleanupQueueImplTest {

    private static final Instant NOW = Instant.parse("2026-12-06T12:00:00Z");

    private final PendingProfileCleanupRepository repository = mock(PendingProfileCleanupRepository.class);
    private final ProfileCleanupQueueImpl queue = new ProfileCleanupQueueImpl(repository,
        new ProfileCleanupProperties(List.of(), Duration.ofMinutes(10), 10, Duration.ofMinutes(1),
            Duration.ofHours(1), Duration.ofMinutes(1), true), Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void queuesThePendingCleanupForTheFirstReconciliationAfterTheBaseBackoff() {
        queue.enqueue(7L);

        ArgumentCaptor<PendingProfileCleanup> saved = ArgumentCaptor.forClass(PendingProfileCleanup.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getAccountId()).isEqualTo(7L);
        assertThat(saved.getValue().getStatus()).isEqualTo(CleanupStatus.PENDING);
        assertThat(saved.getValue().getCreatedAt()).isEqualTo(NOW);
        assertThat(saved.getValue().getNextAttemptAt()).isEqualTo(NOW.plus(Duration.ofMinutes(1)));
    }

    @Test
    void anAccountAlreadyQueuedIsLeftAlone() {
        when(repository.existsByAccountId(7L)).thenReturn(true);

        queue.enqueue(7L);

        verify(repository, never()).save(any());
    }

    @Test
    void aRaceOnTheUniqueKeyIsNotAnError() {
        when(repository.save(any())).thenThrow(new DataIntegrityViolationException("uq_pending_profile_cleanups_account"));

        queue.enqueue(7L);
    }
}
