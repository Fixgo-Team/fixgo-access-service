package co.fixgo.access.config;

import co.fixgo.access.exception.ErrorCode;
import co.fixgo.access.exception.ProblemDetails;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import tools.jackson.databind.json.JsonMapper;

/**
 * Minimal baseline: stateless, only the health endpoint, the registration and the login are public, errors use the standard format.
 * Token validation and role rules arrive with RNF-15 / RNF-16.
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
            @Value("${springdoc.api-docs.enabled:false}") boolean docsEnabled) throws Exception {
        JsonMapper mapper = JsonMapper.builder().build();
        http.csrf(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .formLogin(AbstractHttpConfigurer::disable)
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> {
                a.requestMatchers("/actuator/health/**").permitAll();
                a.requestMatchers(HttpMethod.POST, "/auth/register", "/auth/login").permitAll();
                if (docsEnabled) {
                    a.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll();
                }
                a.anyRequest().authenticated();
            })
            .exceptionHandling(e -> e
                .authenticationEntryPoint((req, res, ex) ->
                    write(mapper, req, res, ErrorCode.UNAUTHORIZED, "Authentication is required"))
                .accessDeniedHandler((req, res, ex) ->
                    write(mapper, req, res, ErrorCode.FORBIDDEN, "You do not have permission to do this")));
        return http.build();
    }

    private static void write(JsonMapper mapper, HttpServletRequest req, HttpServletResponse res,
                              ErrorCode code, String detail) throws IOException {
        ProblemDetail pd = ProblemDetails.of(code, detail, req.getRequestURI());
        // Same fields as the MVC handler's body, written without Spring's ProblemDetail mixin.
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "about:blank");
        body.put("title", pd.getTitle());
        body.put("status", pd.getStatus());
        body.put("detail", pd.getDetail());
        body.put("instance", req.getRequestURI());
        body.putAll(pd.getProperties());
        res.setStatus(code.status().value());
        res.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        res.setCharacterEncoding("UTF-8");
        res.getWriter().write(mapper.writeValueAsString(body));
    }
}
