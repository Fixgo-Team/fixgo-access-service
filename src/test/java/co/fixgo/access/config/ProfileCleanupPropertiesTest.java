package co.fixgo.access.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProfileCleanupPropertiesTest {

    private static ProfileCleanupProperties of(List<Duration> delays, Duration grace, int max, Duration base,
                                               Duration cap, Duration interval) {
        return new ProfileCleanupProperties(delays, grace, max, base, cap, interval, true);
    }

    @Test
    void acceptsValidValues() {
        ProfileCleanupProperties p = of(List.of(Duration.ofSeconds(1)), Duration.ZERO, 1, Duration.ofMinutes(1),
            Duration.ofMinutes(1), Duration.ofMinutes(1));
        assertThat(p.retryDelays()).containsExactly(Duration.ofSeconds(1));
    }

    @Test
    void rejectsInvalidValues() {
        List<Duration> ok = List.of(Duration.ofSeconds(1));
        Duration m = Duration.ofMinutes(1);
        assertThatThrownBy(() -> of(List.of(Duration.ofSeconds(-1)), m, 1, m, m, m))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> of(ok, m, 0, m, m, m)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> of(ok, Duration.ofSeconds(-1), 1, m, m, m)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> of(ok, m, 1, Duration.ZERO, m, m)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> of(ok, m, 1, m, Duration.ofSeconds(1), m)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> of(ok, m, 1, m, m, Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
    }
}
