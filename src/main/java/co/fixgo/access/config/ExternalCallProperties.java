package co.fixgo.access.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Maximum wait for calls to other services (RNF-12: 2 s by default); they must fail in a controlled way. */
@ConfigurationProperties(prefix = "fixgo.external")
public record ExternalCallProperties(
    @DefaultValue("2s") Duration connectTimeout,
    @DefaultValue("2s") Duration readTimeout) {

    public ExternalCallProperties {
        if (connectTimeout.isZero() || connectTimeout.isNegative()
                || readTimeout.isZero() || readTimeout.isNegative()) {
            throw new IllegalArgumentException("External call timeouts must be positive");
        }
    }
}
