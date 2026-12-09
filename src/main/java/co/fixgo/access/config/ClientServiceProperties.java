package co.fixgo.access.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Where client-service is. */
@ConfigurationProperties(prefix = "fixgo.client-service")
public record ClientServiceProperties(@DefaultValue("http://localhost:8086") String baseUrl) {
}
