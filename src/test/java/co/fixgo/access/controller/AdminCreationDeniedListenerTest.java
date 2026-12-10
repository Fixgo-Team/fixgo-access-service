package co.fixgo.access.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.fixgo.access.config.BearerTokenAuthenticationFilter.AuthenticatedUser;
import co.fixgo.access.config.HttpProperties;
import co.fixgo.access.service.impl.AdminCreationAuditor;
import java.util.List;
import org.aopalliance.intercept.MethodInvocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.event.AuthorizationDeniedEvent;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class AdminCreationDeniedListenerTest {

    private AdminCreationAuditor auditor;
    private AdminCreationDeniedListener listener;

    @BeforeEach
    void setUp() {
        auditor = mock(AdminCreationAuditor.class);
        listener = new AdminCreationDeniedListener(auditor, new ClientIpResolver(new HttpProperties(false)));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("203.0.113.7");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void clear() {
        RequestContextHolder.resetRequestAttributes();
    }

    private static MethodInvocation invocationOf(Class<?> type, String method) throws Exception {
        MethodInvocation invocation = mock(MethodInvocation.class);
        java.lang.reflect.Method target = java.util.Arrays.stream(type.getDeclaredMethods())
            .filter(m -> m.getName().equals(method)).findFirst().orElseThrow();
        when(invocation.getMethod()).thenReturn(target);
        return invocation;
    }

    private static AuthorizationDeniedEvent<MethodInvocation> denied(MethodInvocation invocation, Authentication who) {
        return new AuthorizationDeniedEvent<>(() -> who, invocation, mock(AuthorizationResult.class));
    }

    private static Authentication client() {
        return new UsernamePasswordAuthenticationToken(new AuthenticatedUser("uid-c", "CLIENT"), null, List.of());
    }

    @Test
    void aRefusedCallerOfTheAdministratorCreationIsAuditedWithItsUidAndIp() throws Exception {
        listener.onDenied(denied(invocationOf(AdminController.class, "createAdministrator"), client()));

        verify(auditor).failed(AdminCreationAuditor.Reason.DENIED, "uid-c", "203.0.113.7");
    }

    @Test
    void aRefusalOnAnotherMethodIsNotThisAudit() throws Exception {
        listener.onDenied(denied(invocationOf(AuthController.class, "login"), client()));

        verify(auditor, never()).failed(any(), any(), any());
    }

    @Test
    void anEventThatIsNotAMethodInvocationIsIgnored() {
        listener.onDenied(new AuthorizationDeniedEvent<>(() -> client(), "a string", mock(AuthorizationResult.class)));

        verify(auditor, never()).failed(any(), any(), any());
    }

    @Test
    void aRequestRefusedByTheUrlRuleIsAuditedOnlyForTheAdministratorCreation() {
        MockHttpServletRequest create = new MockHttpServletRequest("POST", "/admin/administrators");
        MockHttpServletRequest other = new MockHttpServletRequest("GET", "/admin/administrators");

        listener.onDenied(new AuthorizationDeniedEvent<>(() -> client(), other, mock(AuthorizationResult.class)));
        verify(auditor, never()).failed(any(), any(), any());

        listener.onDenied(new AuthorizationDeniedEvent<>(() -> client(), create, mock(AuthorizationResult.class)));
        verify(auditor).failed(AdminCreationAuditor.Reason.DENIED, "uid-c", "203.0.113.7");
    }

    @Test
    void anAnonymousCallerOrOneWithAnotherPrincipalIsNotAudited() throws Exception {
        Authentication anonymous = new org.springframework.security.authentication.AnonymousAuthenticationToken(
            "key", "anonymousUser", List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority(
                "ROLE_ANONYMOUS")));
        Authentication other = new UsernamePasswordAuthenticationToken("someone", null, List.of());

        listener.onDenied(denied(invocationOf(AdminController.class, "createAdministrator"), anonymous));
        listener.onDenied(denied(invocationOf(AdminController.class, "createAdministrator"), other));
        listener.onDenied(denied(invocationOf(AdminController.class, "createAdministrator"), null));

        verify(auditor, never()).failed(any(), any(), any());
    }

    @Test
    void outsideARequestTheIpIsNull() throws Exception {
        RequestContextHolder.resetRequestAttributes();

        listener.onDenied(denied(invocationOf(AdminController.class, "createAdministrator"), client()));

        verify(auditor).failed(eq(AdminCreationAuditor.Reason.DENIED), eq("uid-c"), eq(null));
    }
}
