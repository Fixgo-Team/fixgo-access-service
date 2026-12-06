package co.fixgo.access.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ExternalCallPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withUserConfiguration(Config.class);

    @EnableConfigurationProperties(ExternalCallProperties.class)
    static class Config { }

    @Test
    void defaultsToTwoSeconds() {
        runner.run(ctx -> {
            ExternalCallProperties p = ctx.getBean(ExternalCallProperties.class);
            assertThat(p.connectTimeout()).isEqualTo(Duration.ofSeconds(2));
            assertThat(p.readTimeout()).isEqualTo(Duration.ofSeconds(2));
        });
    }

    @Test
    void canBeOverriddenByConfiguration() {
        runner.withPropertyValues("fixgo.external.read-timeout=500ms").run(ctx ->
            assertThat(ctx.getBean(ExternalCallProperties.class).readTimeout()).isEqualTo(Duration.ofMillis(500)));
    }

    @Test
    void rejectsZeroOrNegativeTimeouts() {
        assertThatThrownBy(() -> new ExternalCallProperties(Duration.ZERO, Duration.ofSeconds(2)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ExternalCallProperties(Duration.ofSeconds(2), Duration.ofSeconds(-1)))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
