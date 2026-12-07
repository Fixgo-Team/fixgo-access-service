package co.fixgo.access.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.fixgo.access.client.ClientProfileGateway;
import co.fixgo.access.client.ClientProfileGateway.DeleteResult;
import co.fixgo.access.config.ProfileCleanupProperties;
import co.fixgo.access.exception.ExternalServiceException;
import co.fixgo.access.service.ProfileCleanupQueue;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ClientProfileCleanerTest {

    private final ClientProfileGateway gateway = mock(ClientProfileGateway.class);
    private final ProfileCleanupQueue queue = mock(ProfileCleanupQueue.class);
    private final List<Duration> waits = new ArrayList<>();
    private final ProfileCleanupProperties properties = new ProfileCleanupProperties(
        List.of(Duration.ofSeconds(1), Duration.ofSeconds(2)), Duration.ofMinutes(10), 10,
        Duration.ofMinutes(1), Duration.ofHours(1), Duration.ofMinutes(1), true);
    private final ClientProfileCleaner cleaner = new ClientProfileCleaner(gateway, queue, properties, waits::add);

    @AfterEach
    void clearInterrupt() {
        Thread.interrupted();
    }

    @Test
    void aDeletedProfileSettlesItAtOnce() {
        when(gateway.deleteProfile(7L)).thenReturn(DeleteResult.DELETED);

        cleaner.undo(7L, true);

        verify(gateway).deleteProfile(7L);
        assertThat(waits).isEmpty();
        verify(queue, never()).enqueue(anyLong());
    }

    @Test
    void notFoundAfterAnAnsweredCreationIsFinal() {
        when(gateway.deleteProfile(7L)).thenReturn(DeleteResult.NOT_FOUND);

        cleaner.undo(7L, false);

        verify(gateway).deleteProfile(7L);
        assertThat(waits).isEmpty();
    }

    @Test
    void notFoundAfterAnUnknownCreationIsRetriedUntilTheLateProfileIsDeleted() {
        when(gateway.deleteProfile(7L)).thenReturn(DeleteResult.NOT_FOUND, DeleteResult.NOT_FOUND,
            DeleteResult.DELETED);

        cleaner.undo(7L, true);

        verify(gateway, times(3)).deleteProfile(7L);
        assertThat(waits).containsExactly(Duration.ofSeconds(1), Duration.ofSeconds(2));
        verify(queue, never()).enqueue(anyLong());
    }

    @Test
    void anUnknownCreationThatNeverShowsUpIsQueuedAfterTheLastAttempt() {
        when(gateway.deleteProfile(7L)).thenReturn(DeleteResult.NOT_FOUND);

        assertThatThrownBy(() -> cleaner.undo(7L, true)).isInstanceOf(ExternalServiceException.class);

        verify(gateway, times(3)).deleteProfile(7L);
        verify(queue).enqueue(7L);
    }

    @Test
    void aFailingDeleteIsRetriedOnlyWhenTheCreationOutcomeIsUnknown() {
        when(gateway.deleteProfile(7L)).thenThrow(new ExternalServiceException("down"));

        assertThatThrownBy(() -> cleaner.undo(7L, false)).isInstanceOf(ExternalServiceException.class);
        verify(gateway, times(1)).deleteProfile(7L);
        verify(queue).enqueue(7L);

        assertThatThrownBy(() -> cleaner.undo(8L, true)).isInstanceOf(ExternalServiceException.class);
        verify(gateway, times(3)).deleteProfile(8L);
        verify(queue).enqueue(8L);
    }

    @Test
    void aFailureThenSuccessIsSettled() {
        when(gateway.deleteProfile(7L)).thenThrow(new ExternalServiceException("down"))
            .thenReturn(DeleteResult.DELETED);

        cleaner.undo(7L, true);

        verify(queue, never()).enqueue(anyLong());
    }

    @Test
    void anInterruptionStopsTheRetriesQueuesTheCleanupAndKeepsTheFlag() {
        when(gateway.deleteProfile(7L)).thenReturn(DeleteResult.NOT_FOUND);
        ClientProfileCleaner interrupted = new ClientProfileCleaner(gateway, queue, properties, d -> {
            throw new InterruptedException();
        });

        assertThatThrownBy(() -> interrupted.undo(7L, true)).isInstanceOf(ExternalServiceException.class);

        verify(gateway, times(1)).deleteProfile(7L);
        verify(queue).enqueue(7L);
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
    }
}
