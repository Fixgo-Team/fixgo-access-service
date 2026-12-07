package co.fixgo.access.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.lang.reflect.Method;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;

class AccountLockSchedulerTest {

    private final AccountLockSynchronizer synchronizer = mock(AccountLockSynchronizer.class);

    @Test
    void eachRunDelegatesToTheSynchronizer() {
        new AccountLockScheduler(synchronizer).run();

        verify(synchronizer).runOnce();
    }

    @Test
    void theJobHoldsAnInstanceLockSoOnlyOneInstanceRunsIt() throws Exception {
        Method run = AccountLockScheduler.class.getMethod("run");

        assertThat(run.getAnnotation(Scheduled.class)).isNotNull();
        assertThat(run.getAnnotation(SchedulerLock.class).name()).isEqualTo(AccountLockScheduler.LOCK_NAME);
    }
}
