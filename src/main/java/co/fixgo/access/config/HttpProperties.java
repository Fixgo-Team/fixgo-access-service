package co.fixgo.access.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * HTTP edge settings. {@code trustForwardedFor} must be true only when the service sits behind the API
 * Gateway (IC-07) and is not reachable directly: otherwise any caller could forge the audited IP.
 */
@ConfigurationProperties(prefix = "fixgo.http")
public record HttpProperties(@DefaultValue("false") boolean trustForwardedFor) {
}
