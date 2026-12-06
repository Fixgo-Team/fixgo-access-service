package co.fixgo.access.service.impl;

import co.fixgo.access.client.IdentityProvider;
import co.fixgo.access.dto.RegisterRequest;
import co.fixgo.access.dto.RegisterResponse;
import co.fixgo.access.exception.ConflictException;
import co.fixgo.access.exception.FieldValidationException;
import co.fixgo.access.model.Account;
import co.fixgo.access.model.AuditLog;
import co.fixgo.access.model.Role;
import co.fixgo.access.policy.RegistrationPolicy;
import co.fixgo.access.repository.AccountRepository;
import co.fixgo.access.repository.AuditLogRepository;
import co.fixgo.access.repository.RoleRepository;
import co.fixgo.access.service.RegistrationService;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Steps 1-4 of the registration: rules, uniqueness, user in the identity provider, then the account and its
 * audit record in one short local transaction. If the local save fails, the steps already done in this same
 * registration are undone through a {@link RegistrationCompensator}. The remaining steps (client profile,
 * verification email) are added by later tasks.
 */
@Service
public class RegistrationServiceImpl implements RegistrationService {

    private static final Logger log = LoggerFactory.getLogger(RegistrationServiceImpl.class);

    static final String CLIENT_ROLE = "CLIENT";
    static final String AUDIT_MODULE = "AUTH";
    static final String AUDIT_ACTION = "REGISTER";
    static final String COMPENSATION_FAILED_ACTION = "REGISTER_COMPENSATION_FAILED";
    static final int USERNAME_MIN = 3;
    static final int USERNAME_MAX = 50;

    private final RegistrationPolicy policy;
    private final AccountRepository accounts;
    private final RoleRepository roles;
    private final AuditLogRepository audit;
    private final IdentityProvider identityProvider;
    private final Clock clock;
    private final TransactionTemplate transaction;
    private final TransactionTemplate auditTransaction;

    public RegistrationServiceImpl(RegistrationPolicy policy, AccountRepository accounts, RoleRepository roles,
                                   AuditLogRepository audit, IdentityProvider identityProvider, Clock clock,
                                   PlatformTransactionManager transactionManager) {
        this.policy = policy;
        this.accounts = accounts;
        this.roles = roles;
        this.audit = audit;
        this.identityProvider = identityProvider;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
        // A failure record must survive the rollback of the registration.
        this.auditTransaction = new TransactionTemplate(transactionManager);
        this.auditTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    public RegisterResponse register(RegisterRequest request, String ip) {
        try {
            return doRegister(request, ip);
        } catch (RuntimeException e) {
            auditFailure(ip);
            throw e;
        }
    }

    private RegisterResponse doRegister(RegisterRequest request, String ip) {
        policy.validate(request);

        String email = normalizeEmail(request.email());
        String username = normalizeUsername(request.username());
        String documentNumber = normalizeDocument(request.documentNumber());
        checkUniqueness(email, username, request, documentNumber);

        String firebaseUid = identityProvider.createUser(email, request.password());
        RegistrationCompensator undo = new RegistrationCompensator();
        undo.register("identity-user", () -> identityProvider.deleteUser(firebaseUid));
        try {
            Account saved = transaction.execute(status -> {
                Role role = roles.findByName(CLIENT_ROLE)
                    .orElseThrow(() -> new IllegalStateException("Role CLIENT is not seeded"));
                Account account = accounts.saveAndFlush(Account.builder()
                    .firebaseUid(firebaseUid)
                    .email(email)
                    .username(username)
                    .documentType(request.documentType())
                    .documentNumber(documentNumber)
                    .birthDate(request.birthDate())
                    .role(role)
                    .dataConsentAt(clock.instant())
                    .dataPolicyVersion(request.policyVersion())
                    .build());
                audit.save(new AuditLog(account.getId(), AUDIT_ACTION, AUDIT_MODULE, "SUCCESS", ip));
                return account;
            });
            return new RegisterResponse(saved.getId(), saved.getEmail(), saved.getUsername(), saved.getStatus());
        } catch (RuntimeException e) {
            auditCompensationFailures(undo.undoAll(), null, ip);
            if (e instanceof DataIntegrityViolationException dive) {
                throw new ConflictException(conflictMessage(dive));
            }
            throw e;
        }
    }

    static String normalizeEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    /** Ends are stripped; spaces inside are rejected. */
    static String normalizeUsername(String username) {
        String stripped = username.strip();
        if (stripped.length() < USERNAME_MIN || stripped.length() > USERNAME_MAX) {
            throw new FieldValidationException("username",
                "size must be between " + USERNAME_MIN + " and " + USERNAME_MAX);
        }
        if (stripped.chars().anyMatch(Character::isWhitespace)) {
            throw new FieldValidationException("username", "must not contain spaces");
        }
        return stripped;
    }

    /** All whitespace is removed. */
    static String normalizeDocument(String documentNumber) {
        String normalized = documentNumber.replaceAll("\\s+", "");
        if (normalized.isEmpty()) {
            throw new FieldValidationException("documentNumber", "must not be blank");
        }
        return normalized;
    }

    private void checkUniqueness(String email, String username, RegisterRequest request, String documentNumber) {
        if (accounts.existsByEmail(email)) {
            throw new ConflictException("Email already registered");
        }
        if (accounts.existsByUsername(username)) {
            throw new ConflictException("Username already taken");
        }
        if (accounts.existsByRole_NameAndDocumentTypeAndDocumentNumber(
                CLIENT_ROLE, request.documentType(), documentNumber)) {
            throw new ConflictException("Document already registered");
        }
    }

    /** Two registrations can race past the pre-check; the UNIQUE constraints decide, and we name the field. */
    private static String conflictMessage(DataIntegrityViolationException e) {
        String detail = String.valueOf(e.getMostSpecificCause().getMessage());
        if (detail.contains("uq_accounts_email")) {
            return "Email already registered";
        }
        if (detail.contains("uq_accounts_username")) {
            return "Username already taken";
        }
        if (detail.contains("uq_accounts_document_role")) {
            return "Document already registered";
        }
        return "The account already exists";
    }

    /** A step that could not be undone leaves an orphan: record it (names only) for a later reconciliation. */
    private void auditCompensationFailures(List<String> failedSteps, Long accountId, String ip) {
        for (String step : failedSteps) {
            try {
                auditTransaction.executeWithoutResult(status -> audit.save(
                    new AuditLog(accountId, COMPENSATION_FAILED_ACTION + ":" + step, AUDIT_MODULE, "FAILURE", ip)));
            } catch (RuntimeException e) {
                log.error("Could not record the failed compensation of '{}': {}", step, e.getClass().getSimpleName());
            }
        }
    }

    private void auditFailure(String ip) {
        try {
            auditTransaction.executeWithoutResult(
                status -> audit.save(new AuditLog(null, AUDIT_ACTION, AUDIT_MODULE, "FAILURE", ip)));
        } catch (RuntimeException e) {
            log.error("Could not record the failed registration: {}", e.getClass().getSimpleName());
        }
    }
}
