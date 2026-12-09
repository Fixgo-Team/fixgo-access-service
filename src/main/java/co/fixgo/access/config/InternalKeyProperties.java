package co.fixgo.access.config;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Shared key for service-to-service calls to {@code /internal/**} (header X-Internal-Key). It comes only
 * from the environment (INTERNAL_API_KEY), is compared in constant time and never shows in logs or toString().
 */
@ConfigurationProperties(prefix = "fixgo.internal")
public record InternalKeyProperties(String key) {

    public static final String HEADER = "X-Internal-Key";

    /** @throws IllegalStateException if the key is not configured (fail fast when real adapters are used) */
    public String requireKey() {
        if (key == null || key.isBlank()) {
            throw new IllegalStateException("INTERNAL_API_KEY is not set");
        }
        return key;
    }

    /** Constant-time comparison of a received key with the configured one. */
    public boolean matches(String candidate) {
        if (key == null || key.isBlank() || candidate == null) {
            return false;
        }
        return MessageDigest.isEqual(key.getBytes(StandardCharsets.UTF_8), candidate.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public String toString() {
        return "InternalKeyProperties[key=***]";
    }
}
