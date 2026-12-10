package co.fixgo.access.service.impl;

import co.fixgo.access.model.AuditLog;
import co.fixgo.access.repository.AccountRepository;
import co.fixgo.access.repository.AuditLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Records a failed attempt to create an administrator (BD-06): who tried (the account of the caller, when it has one)
 * and why it failed, from where (IP). The audit table has no free-text field, so the reason is part of the action
 * ({@code ADMIN_CREATE_<REASON>}) and the result is always {@code FAILURE}. It never records the body of the request:
 * no password, email or document. It never throws: a failure to audit must not hide the original error.
 */
@Component
public class AdminCreationAuditor {

    private static final Logger log = LoggerFactory.getLogger(AdminCreationAuditor.class);

    static final String ACTION_PREFIX = "ADMIN_CREATE_";

    /** Why the creation failed. */
    public enum Reason {
        /** The caller may not do it: not an administrator, or its account is not active. */
        DENIED,
        /** The new administrator is a minor (RN-10). */
        NOT_ADULT,
        /** A field is invalid after normalization. */
        INVALID,
        /** Email, username or document already used. */
        CONFLICT,
        /** The identity provider failed. */
        UNAVAILABLE,
        /** Anything else. */
        ERROR
    }

    private final AccountRepository accounts;
    private final AuditLogRepository audit;

    public AdminCreationAuditor(AccountRepository accounts, AuditLogRepository audit) {
        this.accounts = accounts;
        this.audit = audit;
    }

    /**
     * @param reason why it failed
     * @param callerUid identity-provider id of the caller; may be null or have no account here
     * @param ip the caller's IP, or null
     */
    public void failed(Reason reason, String callerUid, String ip) {
        try {
            Long callerId = callerUid == null ? null
                : accounts.findByFirebaseUid(callerUid).map(account -> account.getId()).orElse(null);
            audit.save(new AuditLog(callerId, ACTION_PREFIX + reason.name(), RegistrationServiceImpl.AUDIT_MODULE,
                "FAILURE", ip));
        } catch (RuntimeException e) {
            log.error("The failed creation of an administrator could not be audited: {}", e.getClass().getSimpleName());
        }
    }
}
