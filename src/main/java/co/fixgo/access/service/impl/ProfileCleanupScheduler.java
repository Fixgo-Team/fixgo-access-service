package co.fixgo.access.service.impl;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the reconciliation on a timer; ShedLock makes sure only one instance does it at a time (RNF-29, V14). */
@Component
@ConditionalOnProperty(prefix = "fixgo.profile-cleanup", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ProfileCleanupScheduler {

    private static final Logger log = LoggerFactory.getLogger(ProfileCleanupScheduler.class);

    static final String LOCK_NAME = "profile-cleanup-reconciler";

    private final ProfileCleanupReconciler reconciler;

    public ProfileCleanupScheduler(ProfileCleanupReconciler reconciler) {
        this.reconciler = reconciler;
    }

    @Scheduled(fixedDelayString = "${fixgo.profile-cleanup.interval:1m}", initialDelayString = "${fixgo.profile-cleanup.interval:1m}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "PT5M", lockAtLeastFor = "PT10S")
    public void run() {
        int handled = reconciler.runOnce();
        if (handled > 0) {
            log.info("Profile cleanup reconciliation looked at {} entries", handled);
        }
    }
}
