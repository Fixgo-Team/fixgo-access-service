package co.fixgo.access.service.impl;

import co.fixgo.access.client.ClientProfileGateway;
import co.fixgo.access.client.IdentityProvider;
import co.fixgo.access.client.VerificationEmailSender;
import co.fixgo.access.dto.RegisterRequest;
import co.fixgo.access.dto.RegisterResponse;
import co.fixgo.access.exception.ConflictException;
import co.fixgo.access.exception.ExternalServiceException;
import co.fixgo.access.exception.ExternalServiceOutcomeUnknownException;
import co.fixgo.access.exception.FieldValidationException;
import co.fixgo.access.model.Account;
import co.fixgo.access.model.AuditLog;
import co.fixgo.access.model.Role;
import co.fixgo.access.policy.RegistrationPolicy;
import co.fixgo.access.repository.AccountRepository;
import co.fixgo.access.repository.AuditLogRepository;
import co.fixgo.access.repository.RoleRepository;
import co.fixgo.access.service.ProfileCleanup;
import co.fixgo.access.service.RegistrationService;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Steps 1-6 of the registration: rules, uniqueness, user in the identity provider (with its role in the token),
 * the account in one short local transaction. If a later step fails, the steps already done in this same
 * registration are undone through a {@link RegistrationCompensator}. Step 5 creates the client profile and
 * step 6 requests the verification email.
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
    private final ClientProfileGateway clientProfiles;
    private final ProfileCleanup profileCleanup;
    private final VerificationEmailSender emailSender;
    private final Clock clock;
    private final TransactionTemplate transaction;
    private final TransactionTemplate auditTransaction;

    public RegistrationServiceImpl(RegistrationPolicy policy, AccountRepository accounts, RoleRepository roles,
                                   AuditLogRepository audit, IdentityProvider identityProvider,
                                   ClientProfileGateway clientProfiles, ProfileCleanup profileCleanup,
                                   VerificationEmailSender emailSender,
                                   Clock clock,
                                   PlatformTransactionManager transactionManager) {
        this.policy = policy;
        this.accounts = accounts;
        this.roles = roles;
        this.audit = audit;
        this.identityProvider = identityProvider;
        this.clientProfiles = clientProfiles;
        this.profileCleanup = profileCleanup;
        this.emailSender = emailSender;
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
        Long accountId = null;
        try {
            // Step 3b: the role in the token (RNF-16). A failure deletes the user, as any later step does.
            identityProvider.assignRole(firebaseUid, CLIENT_ROLE);
            Account saved = saveAccount(request, email, username, documentNumber, firebaseUid);
            accountId = saved.getId();
            registerAccountUndo(undo, accountId);
            createClientProfile(undo, accountId, request);
            sendVerificationEmail(email);
            recordSuccess(accountId, ip);
            return new RegisterResponse(saved.getId(), saved.getEmail(), saved.getUsername(), saved.getStatus());
        } catch (RuntimeException e) {
            auditCompensationFailures(undo.undoAll(), accountId, ip);
            if (e instanceof DataIntegrityViolationException dive) {
                throw new ConflictException(conflictMessage(dive));
            }
            throw e;
        }
    }

    /** Step 4: the account, in one short local transaction. */
    private Account saveAccount(RegisterRequest request, String email, String username, String documentNumber,
                                String firebaseUid) {
        return transaction.execute(status -> {
            Role role = roles.findByName(CLIENT_ROLE)
                .orElseThrow(() -> new IllegalStateException("Role CLIENT is not seeded"));
            return accounts.saveAndFlush(Account.builder()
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
        });
    }

    /**
     * Physical delete (exception to RN-08, pending instructor confirmation): only the row created by this same
     * registration, which cannot have history yet.
     */
    private void registerAccountUndo(RegistrationCompensator undo, long accountId) {
        undo.register("account", () -> transaction.executeWithoutResult(status -> accounts.deleteById(accountId)));
    }

    /**
     * Step 5. The undo is registered first: after a timeout the profile may exist on the other side, or appear
     * there later. If the call got no answer, the undo retries the delete (a 404 proves nothing yet) and queues
     * what it cannot settle for the reconciliation. A 409 here is not "the user's profile already exists" (the
     * account id is new), so it is reported as a failure of the other service.
     */
    private void createClientProfile(RegistrationCompensator undo, long accountId, RegisterRequest request) {
        AtomicBoolean outcomeUnknown = new AtomicBoolean(false);
        undo.register("client-profile", () -> profileCleanup.undo(accountId, outcomeUnknown.get()));
        try {
            clientProfiles.createProfile(new ClientProfileGateway.NewClientProfile(
                accountId, request.fullName().strip(), request.phone().strip()));
        } catch (ConflictException e) {
            throw new ExternalServiceException("client-service is unavailable");
        } catch (ExternalServiceOutcomeUnknownException e) {
            outcomeUnknown.set(true);
            throw e;
        }
    }

    /**
     * Step 6. Nothing to undo: an email cannot be taken back, and the link points to a user that the
     * compensation removes. Without verification the account cannot log in anyway.
     */
    private void sendVerificationEmail(String email) {
        emailSender.send(new VerificationEmailSender.VerificationEmail(email, identityProvider.verificationLink(email)));
    }

    /** The success record is written last, so a registration that gets undone is never audited as successful. */
    private void recordSuccess(long accountId, String ip) {
        transaction.executeWithoutResult(
            status -> audit.save(new AuditLog(accountId, AUDIT_ACTION, AUDIT_MODULE, "SUCCESS", ip)));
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
