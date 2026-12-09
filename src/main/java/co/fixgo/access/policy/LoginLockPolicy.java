package co.fixgo.access.policy;

import java.time.Duration;
import org.springframework.stereotype.Component;

/** RF1.2: the account is locked for 15 minutes after 5 consecutive failed logins. */
@Component
public class LoginLockPolicy {

    static final int MAX_FAILED_ATTEMPTS = 5;
    static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    public int maxFailedAttempts() {
        return MAX_FAILED_ATTEMPTS;
    }

    public Duration lockDuration() {
        return LOCK_DURATION;
    }
}
