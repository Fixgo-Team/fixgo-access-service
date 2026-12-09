package co.fixgo.access.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.time.Duration;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;

class ProfileCleanupSchedulerTest {

    private final ProfileCleanupReconciler reconciler = mock(ProfileCleanupReconciler.class);
    private final ProfileCleanupScheduler scheduler = new ProfileCleanupScheduler(reconciler);

    @Test
    void eachRunDelegatesToTheReconciler() {
        when(reconciler.runOnce()).thenReturn(2);

        scheduler.run();

        verify(reconciler).runOnce();
    }

    @Test
    void theJobHoldsAnInstanceLockSoOnlyOneInstanceRunsIt() throws Exception {
        Method run = ProfileCleanupScheduler.class.getMethod("run");

        assertThat(run.getAnnotation(Scheduled.class)).isNotNull();
        assertThat(run.getAnnotation(SchedulerLock.class).name()).isEqualTo(ProfileCleanupScheduler.LOCK_NAME);
    }

    @Test
    void theThreadSleeperWaits() throws Exception {
        long start = System.nanoTime();
        new ThreadSleeper().sleep(Duration.ofMillis(30));
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThanOrEqualTo(Duration.ofMillis(25));
    }
}
