package co.fixgo.access.policy;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class LoginRateLimitPolicyTest {

    private final LoginRateLimitPolicy policy = new LoginRateLimitPolicy();

    @Test
    void tenAttemptsAreAllowedAndTheEleventhIsNot() {
        assertThat(policy.allows(1)).isTrue();
        assertThat(policy.allows(10)).isTrue();
        assertThat(policy.allows(11)).isFalse();
    }

    @Test
    void theWindowIsFiveMinutes() {
        assertThat(policy.windowStart(Instant.parse("2026-12-07T12:05:00Z")))
            .isEqualTo(Instant.parse("2026-12-07T12:00:00Z"));
    }
}
