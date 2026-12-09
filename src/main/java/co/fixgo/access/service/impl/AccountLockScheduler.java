package co.fixgo.access.service.impl;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Ends the expired locks on a timer; ShedLock makes sure only one instance does it at a time (RNF-29, V14). */
@Component
@ConditionalOnProperty(prefix = "fixgo.account-lock", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AccountLockScheduler {

    static final String LOCK_NAME = "account-lock-synchronizer";

    private final AccountLockSynchronizer synchronizer;

    public AccountLockScheduler(AccountLockSynchronizer synchronizer) {
        this.synchronizer = synchronizer;
    }

    @Scheduled(fixedDelayString = "${fixgo.account-lock.sync-interval:30s}", initialDelayString = "${fixgo.account-lock.sync-interval:30s}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "PT5M", lockAtLeastFor = "PT10S")
    public void run() {
        synchronizer.runOnce();
    }
}
