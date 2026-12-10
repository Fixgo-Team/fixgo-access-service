package co.fixgo.access.controller;

import co.fixgo.access.config.BearerTokenAuthenticationFilter.AuthenticatedUser;
import co.fixgo.access.service.impl.AdminCreationAuditor;
import jakarta.servlet.http.HttpServletRequest;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.context.event.EventListener;
import org.springframework.security.authorization.event.AuthorizationDeniedEvent;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Audits the callers that are refused on {@code POST /admin/administrators} before the service runs: a client or a
 * provider that tried to create an administrator ({@code @PreAuthorize}), or a valid token without a role (URL rule).
 * Only the identity of the caller and the IP are recorded.
 */
@Component
public class AdminCreationDeniedListener {

    private final AdminCreationAuditor auditor;
    private final ClientIpResolver ipResolver;

    public AdminCreationDeniedListener(AdminCreationAuditor auditor, ClientIpResolver ipResolver) {
        this.auditor = auditor;
        this.ipResolver = ipResolver;
    }

    @EventListener
    public void onDenied(AuthorizationDeniedEvent<?> event) {
        if (!isTheAdministratorCreation(event.getObject())) {
            return;
        }
        // Only a caller that proved who it is is worth a record: an anonymous one is just a 401, with nobody to name.
        if (event.getAuthentication().get() != null
                && event.getAuthentication().get().getPrincipal() instanceof AuthenticatedUser user) {
            auditor.failed(AdminCreationAuditor.Reason.DENIED, user.uid(), currentIp());
        }
    }

    /** The refusal of the method by role, or of the request by the URL rule (a valid token without a role). */
    private static boolean isTheAdministratorCreation(Object refused) {
        if (refused instanceof MethodInvocation invocation) {
            return invocation.getMethod().getDeclaringClass() == AdminController.class
                && "createAdministrator".equals(invocation.getMethod().getName());
        }
        // The URL rule publishes the refused request itself.
        if (refused instanceof HttpServletRequest request) {
            return "POST".equals(request.getMethod()) && "/admin/administrators".equals(request.getRequestURI());
        }
        return false;
    }

    private String currentIp() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            HttpServletRequest request = attributes.getRequest();
            return ipResolver.resolve(request);
        }
        return null;
    }
}
