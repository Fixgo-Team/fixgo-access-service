package co.fixgo.access.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.fixgo.access.client.TokenVerifier;
import co.fixgo.access.client.TokenVerifier.VerifiedToken;
import co.fixgo.access.config.BearerTokenAuthenticationFilter.AuthenticatedUser;
import co.fixgo.access.exception.ExternalServiceException;
import jakarta.servlet.FilterChain;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.json.JsonMapper;

class BearerTokenAuthenticationFilterTest {

    private TokenVerifier verifier;
    private BearerTokenAuthenticationFilter filter;
    private MockHttpServletRequest request;
    private MockHttpServletResponse response;
    private FilterChain chain;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        verifier = mock(TokenVerifier.class);
        filter = new BearerTokenAuthenticationFilter(verifier, JsonMapper.builder().build());
        request = new MockHttpServletRequest("GET", "/admin/administrators");
        response = new MockHttpServletResponse();
        chain = mock(FilterChain.class);
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private Authentication authentication() {
        return SecurityContextHolder.getContext().getAuthentication();
    }

    @Test
    void withoutAuthorizationHeaderTheRequestStaysAnonymousAndGoesOn() throws Exception {
        filter.doFilter(request, response, chain);

        assertThat(authentication()).isNull();
        verify(chain).doFilter(request, response);
        verifyNoInteractions(verifier);
    }

    @Test
    void anotherSchemeIsNotCheckedAsAToken() throws Exception {
        request.addHeader("Authorization", "Basic dXNlcjpwYXNz");

        filter.doFilter(request, response, chain);

        assertThat(authentication()).isNull();
        verify(chain).doFilter(request, response);
        verifyNoInteractions(verifier);
    }

    @Test
    void aValidTokenAuthenticatesWithTheAuthorityOfItsRole() throws Exception {
        request.addHeader("Authorization", "bearer  the-token ");
        when(verifier.verify("the-token")).thenReturn(Optional.of(new VerifiedToken("uid-1", "ADMIN")));

        filter.doFilter(request, response, chain);

        assertThat(authentication().getPrincipal()).isEqualTo(new AuthenticatedUser("uid-1", "ADMIN"));
        assertThat(authentication().getAuthorities()).extracting(Object::toString).containsExactly("ROLE_ADMIN");
        verify(chain).doFilter(request, response);
    }

    @Test
    void aValidTokenWithoutAKnownRoleIsAuthenticatedButHasNoAuthority() throws Exception {
        for (String role : new String[] {null, "OWNER", "admin", ""}) {
            SecurityContextHolder.clearContext();
            MockHttpServletRequest req = new MockHttpServletRequest("GET", "/admin/administrators");
            req.addHeader("Authorization", "Bearer t");
            when(verifier.verify("t")).thenReturn(Optional.of(new VerifiedToken("uid-2", role)));

            filter.doFilter(req, response, chain);

            assertThat(authentication()).as("role " + role).isNotNull();
            assertThat(authentication().getAuthorities()).as("role " + role).isEmpty();
            assertThat(authentication().getPrincipal()).isEqualTo(new AuthenticatedUser("uid-2", null));
        }
    }

    @Test
    void anInvalidTokenLeavesTheRequestAnonymous() throws Exception {
        request.addHeader("Authorization", "Bearer forged");
        when(verifier.verify("forged")).thenReturn(Optional.empty());

        filter.doFilter(request, response, chain);

        assertThat(authentication()).isNull();
        verify(chain).doFilter(request, response);
    }

    @Test
    void ifTheProviderIsUnreachableTheAnswerIs503AndTheRequestDoesNotGoOn() throws Exception {
        request.addHeader("Authorization", "Bearer some-token-value");
        when(verifier.verify("some-token-value")).thenThrow(new ExternalServiceException("down"));

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(response.getContentAsString()).contains("SERVICE_UNAVAILABLE")
            .doesNotContain("some-token-value");
        verify(chain, never()).doFilter(request, response);
        assertThat(authentication()).isNull();
    }
}
