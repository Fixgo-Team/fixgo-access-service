package co.fixgo.access.config;

import co.fixgo.access.client.TokenVerifier;
import co.fixgo.access.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationEventPublisher;
import org.springframework.security.authorization.SpringAuthorizationEventPublisher;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stateless. Only the health endpoint, the registration and the login are public; everything else needs a valid access
 * token (IC-03) with one of the three roles (RNF-16), and each operation narrows it with {@code @PreAuthorize}. Errors
 * use the standard format. Whether the token was revoked (RF1.4) and the state of the account (RNF-15) are not checked
 * here.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    /** Publishes an event when a method is refused, so that a refused attempt on an administrator operation is audited. */
    @Bean
    AuthorizationEventPublisher authorizationEventPublisher(ApplicationEventPublisher publisher) {
        return new SpringAuthorizationEventPublisher(publisher);
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, TokenVerifier tokenVerifier,
            @Value("${springdoc.api-docs.enabled:false}") boolean docsEnabled) throws Exception {
        JsonMapper mapper = JsonMapper.builder().build();
        http.csrf(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .formLogin(AbstractHttpConfigurer::disable)
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .addFilterBefore(new BearerTokenAuthenticationFilter(tokenVerifier, mapper),
                UsernamePasswordAuthenticationFilter.class)
            .authorizeHttpRequests(a -> {
                a.requestMatchers("/actuator/health/**").permitAll();
                a.requestMatchers(HttpMethod.POST, "/auth/register", "/auth/login").permitAll();
                if (docsEnabled) {
                    a.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll();
                }
                // A valid token without one of the three roles is refused too (403), not let in as "authenticated".
                a.anyRequest().hasAnyRole("CLIENT", "PROVIDER", "ADMIN");
            })
            .exceptionHandling(e -> e
                .authenticationEntryPoint((req, res, ex) ->
                    ProblemResponseWriter.write(mapper, req, res, ErrorCode.UNAUTHORIZED, "Authentication is required"))
                .accessDeniedHandler((req, res, ex) ->
                    ProblemResponseWriter.write(mapper, req, res, ErrorCode.FORBIDDEN, "You do not have permission to do this")));
        return http.build();
    }
}
