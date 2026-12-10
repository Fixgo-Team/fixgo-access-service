package co.fixgo.access.config;

import co.fixgo.access.client.TokenVerifier;
import co.fixgo.access.exception.ErrorCode;
import co.fixgo.access.exception.ExternalServiceException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Authenticates a private request from {@code Authorization: Bearer <token>} (IC-03, RNF-16). A valid token whose
 * {@code role} claim is CLIENT, PROVIDER or ADMIN gets the authority {@code ROLE_<role>}; a valid token without one of
 * those roles is authenticated but has no authority, so every protected rule refuses it (403). A missing, malformed,
 * forged or expired token leaves the request anonymous (401 where authentication is required). If the identity
 * provider cannot be reached to check the token the answer is 503. The token is never logged.
 *
 * <p>Not a Spring bean on purpose: as a bean it would also be registered as a servlet filter and run twice.
 */
public class BearerTokenAuthenticationFilter extends OncePerRequestFilter {

    static final Set<String> ROLES = Set.of("CLIENT", "PROVIDER", "ADMIN");
    private static final String PREFIX = "Bearer ";

    /** The caller of a request: its id in the identity provider and its role (null if the token has none). */
    public record AuthenticatedUser(String uid, String role) {
    }

    private final TokenVerifier verifier;
    private final JsonMapper mapper;

    public BearerTokenAuthenticationFilter(TokenVerifier verifier, JsonMapper mapper) {
        this.verifier = verifier;
        this.mapper = mapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.regionMatches(true, 0, PREFIX, 0, PREFIX.length())) {
            Optional<TokenVerifier.VerifiedToken> token;
            try {
                token = verifier.verify(header.substring(PREFIX.length()).strip());
            } catch (ExternalServiceException e) {
                ProblemResponseWriter.write(mapper, request, response, ErrorCode.SERVICE_UNAVAILABLE,
                    "The identity provider is unavailable");
                return;
            }
            token.ifPresent(verified -> {
                String role = verified.role() != null && ROLES.contains(verified.role()) ? verified.role() : null;
                List<SimpleGrantedAuthority> authorities = role == null ? List.of()
                    : List.of(new SimpleGrantedAuthority("ROLE_" + role));
                SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                    new AuthenticatedUser(verified.uid(), role), null, authorities));
            });
        }
        chain.doFilter(request, response);
    }
}
