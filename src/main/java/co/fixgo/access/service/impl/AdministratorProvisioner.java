package co.fixgo.access.service.impl;

import co.fixgo.access.client.IdentityProvider;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The part that is the same whoever asks for an administrator (the startup seeding or another administrator, RF1.3):
 * given the id of an identity user that already exists, it marks the email as verified, puts the {@code ADMIN} role in
 * the token and saves the ACTIVE account with its audit record. If a step fails the identity user is deleted (as in a
 * failed registration) and the failure is rethrown. Neither the password nor the email is ever logged.
 */
@Component
public class AdministratorProvisioner {

    private static final Logger log = LoggerFactory.getLogger(AdministratorProvisioner.class);

    static final String ADMIN_ROLE = "ADMIN";

    /** Data of the new administrator, already normalized and validated. The password is not part of it. */
    public record NewAdministrator(String email, String username, DocumentType documentType, String documentNumber,
                                   LocalDate birthDate) {
        @Override
        public String toString() {
            return "NewAdministrator[***]";
        }
    }

    private final RoleRepository roles;
    private final AccountRepository accounts;
    private final AuditLogRepository audit;
    private final IdentityProvider identityProvider;
    private final RegistrationPolicy policy;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public AdministratorProvisioner(RoleRepository roles, AccountRepository accounts, AuditLogRepository audit,
                                    IdentityProvider identityProvider, RegistrationPolicy policy, Clock clock,
                                    PlatformTransactionManager transactionManager) {
        this.roles = roles;
        this.accounts = accounts;
        this.audit = audit;
        this.identityProvider = identityProvider;
        this.policy = policy;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /**
     * @param uid the identity user, already created
     * @param auditAction what is recorded (ADMIN_SEEDED, ADMIN_CREATED)
     * @param actorAccountId who asked for it, or null when it is the new account itself (the seeding)
     * @param ip the caller's IP, or null
     */
    public Account complete(String uid, NewAdministrator admin, String auditAction, Long actorAccountId, String ip) {
        try {
            identityProvider.markEmailVerified(uid);
            identityProvider.assignRole(uid, ADMIN_ROLE);
            return save(uid, admin, auditAction, actorAccountId, ip);
        } catch (RuntimeException e) {
            undo(uid);
            throw e;
        }
    }

    private Account save(String uid, NewAdministrator admin, String auditAction, Long actorAccountId, String ip) {
        return transaction.execute(status -> {
            Role role = roles.findByName(ADMIN_ROLE)
                .orElseThrow(() -> new IllegalStateException("Role ADMIN is not seeded"));
            Account account = Account.builder()
                .firebaseUid(uid)
                .email(admin.email())
                .username(admin.username())
                .documentType(admin.documentType())
                .documentNumber(admin.documentNumber())
                .birthDate(admin.birthDate())
                .role(role)
                // An administrator does not fill in the registration form: consent is dated at the creation.
                .dataConsentAt(clock.instant())
                .dataPolicyVersion(policy.currentPolicyVersion())
                .build();
            account.activate();
            Account saved = accounts.saveAndFlush(account);
            audit.save(new AuditLog(actorAccountId != null ? actorAccountId : saved.getId(), auditAction,
                RegistrationServiceImpl.AUDIT_MODULE, "SUCCESS", ip));
            return saved;
        });
    }

    /** Deletes the identity user left by a failure. Never throws: a failure here is logged for the operator. */
    public void undo(String uid) {
        try {
            identityProvider.deleteUser(uid);
        } catch (RuntimeException e) {
            log.error("Administrator: the identity user could not be deleted after a failure, delete it by hand: {}",
                e.getClass().getSimpleName());
        }
    }
}
