package co.fixgo.access.policy;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class LoginLockPolicyTest {

    @Test
    void locksFifteenMinutesAfterFiveFailures() {
        LoginLockPolicy policy = new LoginLockPolicy();

        assertThat(policy.maxFailedAttempts()).isEqualTo(5);
        assertThat(policy.lockDuration()).isEqualTo(Duration.ofMinutes(15));
    }
}
