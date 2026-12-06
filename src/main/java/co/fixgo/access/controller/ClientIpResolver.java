package co.fixgo.access.controller;

import co.fixgo.access.config.HttpProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

/** IP of the caller for the audit record: the socket address, or the first X-Forwarded-For hop if trusted. */
@Component
public class ClientIpResolver {

    private static final String FORWARDED_FOR = "X-Forwarded-For";
    private static final int IP_MAX = 45; // audit_log.ip is VARCHAR(45)

    private final boolean trustForwardedFor;

    public ClientIpResolver(HttpProperties properties) {
        this.trustForwardedFor = properties.trustForwardedFor();
    }

    public String resolve(HttpServletRequest request) {
        String candidate = null;
        if (trustForwardedFor) {
            String header = request.getHeader(FORWARDED_FOR);
            if (header != null && !header.isBlank()) {
                candidate = header.split(",")[0].strip();
            }
        }
        if (candidate == null || candidate.isEmpty()) {
            candidate = request.getRemoteAddr();
        }
        if (candidate == null) {
            return null;
        }
        return candidate.length() > IP_MAX ? candidate.substring(0, IP_MAX) : candidate;
    }
}
