package co.fixgo.access.service.impl;

import co.fixgo.access.client.CredentialVerifier;
import co.fixgo.access.client.IdentityProvider;
import co.fixgo.access.config.AdminSeedProperties;
import co.fixgo.access.exception.ConflictException;
import co.fixgo.access.exception.ExternalServiceException;
import co.fixgo.access.model.Account;
import co.fixgo.access.model.AuditLog;
import co.fixgo.access.model.DocumentType;
import co.fixgo.access.model.Role;
import co.fixgo.access.policy.RegistrationPolicy;
import co.fixgo.access.repository.AccountRepository;
import co.fixgo.access.repository.AuditLogRepository;
import co.fixgo.access.repository.RoleRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Creates the initial administrator at startup (RF1.3, decision V11) from {@link AdminSeedProperties}: the user in
 * the identity provider with the email already verified and the {@code ADMIN} role in the token (RNF-16), and the
 * account, ACTIVE, with an {@code ADMIN_SEEDED} audit record. Nothing is created when it is not configured or when the
 * account already exists, so it is safe to run on every start. A half-configured or invalid seed stops the startup;
 * a failure of the identity provider does not (login must stay up), it is logged and tried again at the next start.
 * If saving the account fails, the identity user is deleted, as in a failed registration. Neither the password nor the
 * email is ever logged.
 *
 * <p>The first call to the identity provider after a cold start can exceed the 2 s limit (RNF-12) and still create the
 * user. So the creation is tried up to {@value #CREATE_ATTEMPTS} times, and a user that already exists with the same
 * email and password (the leftover of an attempt that timed out) is adopted instead of reported.
 */
@Service
public class AdminSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminSeeder.class);

    static final String ADMIN_ROLE = "ADMIN";
    static final String AUDIT_ACTION = "ADMIN_SEEDED";
    static final int CREATE_ATTEMPTS = 3;
    static final int PASSWORD_MIN = 8;
    static final int PASSWORD_MAX = 128;
    private static final Pattern PASSWORD_RULE = Pattern.compile("^(?=.*[A-Za-z])(?=.*\\d).+$");
    private static final Pattern EMAIL_RULE = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    /** What a run did, for the tests and the log. */
    public enum Outcome { NOT_CONFIGURED, ALREADY_EXISTS, CREATED, FAILED }

    private final AdminSeedProperties properties;
    private final RegistrationPolicy policy;
    private final AccountRepository accounts;
    private final RoleRepository roles;
    private final AuditLogRepository audit;
    private final IdentityProvider identityProvider;
    private final CredentialVerifier credentials;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public AdminSeeder(AdminSeedProperties properties, RegistrationPolicy policy, AccountRepository accounts,
                       RoleRepository roles, AuditLogRepository audit, IdentityProvider identityProvider,
                       CredentialVerifier credentials, Clock clock, PlatformTransactionManager transactionManager) {
        this.properties = properties;
        this.policy = policy;
        this.accounts = accounts;
        this.roles = roles;
        this.audit = audit;
        this.identityProvider = identityProvider;
        this.credentials = credentials;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    public void run(ApplicationArguments args) {
        seed();
    }

    /** @throws IllegalStateException if the seed is half-configured or invalid, or clashes with another account */
    public Outcome seed() {
        if (properties.isEmpty()) {
            log.info("Initial administrator: not configured, nothing to seed");
            return Outcome.NOT_CONFIGURED;
        }
        Seed seed = validated();
        if (accounts.existsByEmail(seed.email())) {
            log.info("Initial administrator: the account already exists, nothing to do");
            return Outcome.ALREADY_EXISTS;
        }
        if (accounts.existsByUsername(seed.username())) {
            throw new IllegalStateException("ADMIN_SEED_USERNAME is already used by another account");
        }
        if (accounts.existsByRole_NameAndDocumentTypeAndDocumentNumber(ADMIN_ROLE, seed.documentType(),
                seed.documentNumber())) {
            throw new IllegalStateException("The administrator document is already used by another administrator");
        }
        return create(seed);
    }

    private Outcome create(Seed seed) {
        String uid = obtainIdentityUser(seed);
        if (uid == null) {
            return Outcome.FAILED;
        }
        try {
            identityProvider.markEmailVerified(uid);
            identityProvider.assignRole(uid, ADMIN_ROLE);
            save(seed, uid);
            log.info("Initial administrator created");
            return Outcome.CREATED;
        } catch (RuntimeException e) {
            undo(uid);
            // Another instance may have saved the same account a moment earlier: then there is nothing to do.
            if (e instanceof DataIntegrityViolationException && accounts.existsByEmail(seed.email())) {
                log.info("Initial administrator: created by another instance");
                return Outcome.ALREADY_EXISTS;
            }
            log.error("Initial administrator could not be created, it will be tried again at the next start: {}",
                e.getClass().getSimpleName());
            return Outcome.FAILED;
        }
    }

    /** The uid of the identity user: created now, or adopted if a previous attempt left it. Null if it cannot be had. */
    private String obtainIdentityUser(Seed seed) {
        for (int attempt = 1; attempt <= CREATE_ATTEMPTS; attempt++) {
            try {
                return identityProvider.createUser(seed.email(), seed.password());
            } catch (ConflictException e) {
                return adopt(seed);
            } catch (ExternalServiceException e) {
                log.warn("Initial administrator: the identity provider did not answer (attempt {} of {})", attempt,
                    CREATE_ATTEMPTS);
            } catch (RuntimeException e) {
                log.error("Initial administrator: the identity provider failed: {}", e.getClass().getSimpleName());
                return null;
            }
        }
        log.error("Initial administrator: the identity provider is unavailable, it will be tried again at the next start");
        return null;
    }

    /** The user exists but there is no account: it is ours only if the configured password opens it. */
    private String adopt(Seed seed) {
        try {
            var session = credentials.verify(seed.email(), seed.password());
            if (session.isPresent()) {
                log.info("Initial administrator: adopting the identity user left by an earlier attempt");
                return session.get().uid();
            }
        } catch (RuntimeException e) {
            log.error("Initial administrator: the identity user could not be checked, it will be tried again at the "
                + "next start: {}", e.getClass().getSimpleName());
            return null;
        }
        log.error("Initial administrator: the identity provider already has this email with another password and "
            + "there is no account. Delete that user in the identity provider and restart");
        return null;
    }

    private void save(Seed seed, String uid) {
        transaction.executeWithoutResult(status -> {
            Role role = roles.findByName(ADMIN_ROLE)
                .orElseThrow(() -> new IllegalStateException("Role ADMIN is not seeded"));
            Account account = Account.builder()
                .firebaseUid(uid)
                .email(seed.email())
                .username(seed.username())
                .documentType(seed.documentType())
                .documentNumber(seed.documentNumber())
                .birthDate(seed.birthDate())
                .role(role)
                // The administrator does not fill in the registration form: consent is dated at the seeding.
                .dataConsentAt(clock.instant())
                .dataPolicyVersion(policy.currentPolicyVersion())
                .build();
            account.activate();
            Account saved = accounts.saveAndFlush(account);
            audit.save(new AuditLog(saved.getId(), AUDIT_ACTION, RegistrationServiceImpl.AUDIT_MODULE, "SUCCESS", null));
        });
    }

    private void undo(String uid) {
        try {
            identityProvider.deleteUser(uid);
        } catch (RuntimeException e) {
            log.error("Initial administrator: the identity user could not be deleted after a failure, delete it by "
                + "hand: {}", e.getClass().getSimpleName());
        }
    }

    /** Normalizes and checks the seed with the same rules as a registration; the messages never quote a value. */
    private Seed validated() {
        var missing = properties.missing();
        if (!missing.isEmpty()) {
            throw new IllegalStateException("The initial administrator is half configured, missing: "
                + String.join(", ", missing));
        }
        String email = RegistrationServiceImpl.normalizeEmail(properties.email());
        if (email.length() > 254 || !EMAIL_RULE.matcher(email).matches()) {
            throw invalid("ADMIN_SEED_EMAIL", "is not a valid email");
        }
        String password = properties.password();
        if (password.length() < PASSWORD_MIN || password.length() > PASSWORD_MAX
                || !PASSWORD_RULE.matcher(password).matches()) {
            throw invalid("ADMIN_SEED_PASSWORD", "must have 8 to 128 characters with a letter and a number");
        }
        String username;
        try {
            username = RegistrationServiceImpl.normalizeUsername(properties.username());
        } catch (RuntimeException e) {
            throw invalid("ADMIN_SEED_USERNAME", "must have 3 to 50 characters and no inner spaces");
        }
        DocumentType documentType;
        try {
            documentType = DocumentType.valueOf(properties.documentType().strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw invalid("ADMIN_SEED_DOCUMENT_TYPE", "must be CC, CE or PASSPORT");
        }
        String documentNumber = RegistrationServiceImpl.normalizeDocument(properties.documentNumber());
        LocalDate birthDate;
        try {
            birthDate = LocalDate.parse(properties.birthDate().strip());
        } catch (DateTimeParseException e) {
            throw invalid("ADMIN_SEED_BIRTH_DATE", "must be a date as yyyy-MM-dd");
        }
        if (!policy.isAdult(birthDate)) {
            throw invalid("ADMIN_SEED_BIRTH_DATE", "must be of legal age (RN-10)");
        }
        return new Seed(email, password, username, documentType, documentNumber, birthDate);
    }

    private static IllegalStateException invalid(String variable, String rule) {
        return new IllegalStateException(variable + " " + rule);
    }

    private record Seed(String email, String password, String username, DocumentType documentType,
                        String documentNumber, LocalDate birthDate) {
        @Override
        public String toString() {
            return "Seed[***]";
        }
    }
}
