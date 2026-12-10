package co.fixgo.access.service.impl;

import co.fixgo.access.client.IdentityProvider;
import co.fixgo.access.dto.AdministratorResponse;
import co.fixgo.access.dto.CreateAdministratorRequest;
import co.fixgo.access.exception.BusinessRuleException;
import co.fixgo.access.exception.ConflictException;
import co.fixgo.access.exception.ExternalServiceException;
import co.fixgo.access.exception.FieldValidationException;
import co.fixgo.access.model.Account;
import co.fixgo.access.model.AccountStatus;
import co.fixgo.access.policy.RegistrationPolicy;
import co.fixgo.access.repository.AccountRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * An administrator creates another one (RF1.3). Only an ACTIVE account with the ADMIN role in our own database may do
 * it, on top of the role in the token: a suspended administrator with a token that has not expired is refused. The
 * identity user is created first; the rest (verified email, role in the token, account, audit) is the same as for the
 * initial administrator and is undone as a whole if a step fails. A failed attempt is audited ({@link AdminCreationAuditor}).
 */
@Service
public class AdministratorServiceImpl implements co.fixgo.access.service.AdministratorService {

    static final String AUDIT_ACTION = "ADMIN_CREATED";

    private final AccountRepository accounts;
    private final IdentityProvider identityProvider;
    private final AdministratorProvisioner provisioner;
    private final RegistrationPolicy policy;
    private final AdminCreationAuditor auditor;
    private final TransactionTemplate readOnly;

    public AdministratorServiceImpl(AccountRepository accounts, IdentityProvider identityProvider,
                                    AdministratorProvisioner provisioner, RegistrationPolicy policy,
                                    AdminCreationAuditor auditor, PlatformTransactionManager transactionManager) {
        this.accounts = accounts;
        this.identityProvider = identityProvider;
        this.provisioner = provisioner;
        this.policy = policy;
        this.auditor = auditor;
        this.readOnly = new TransactionTemplate(transactionManager);
        this.readOnly.setReadOnly(true);
    }

    @Override
    public AdministratorResponse create(CreateAdministratorRequest request, String actorUid, String ip) {
        try {
            return doCreate(request, actorUid, ip);
        } catch (RuntimeException e) {
            // The attempt that failed is audited (who, why, from where); the original error is rethrown as it is.
            auditor.failed(reasonOf(e), actorUid, ip);
            throw e;
        }
    }

    private static AdminCreationAuditor.Reason reasonOf(RuntimeException e) {
        if (e instanceof AccessDeniedException) {
            return AdminCreationAuditor.Reason.DENIED;
        }
        if (e instanceof BusinessRuleException) {
            return AdminCreationAuditor.Reason.NOT_ADULT;
        }
        if (e instanceof FieldValidationException) {
            return AdminCreationAuditor.Reason.INVALID;
        }
        if (e instanceof ConflictException) {
            return AdminCreationAuditor.Reason.CONFLICT;
        }
        if (e instanceof ExternalServiceException) {
            return AdminCreationAuditor.Reason.UNAVAILABLE;
        }
        return AdminCreationAuditor.Reason.ERROR;
    }

    private AdministratorResponse doCreate(CreateAdministratorRequest request, String actorUid, String ip) {
        long actorId = requireActiveAdministrator(actorUid);
        if (!policy.isAdult(request.birthDate())) {
            throw new BusinessRuleException("The administrator must be of legal age");
        }
        String email = RegistrationServiceImpl.normalizeEmail(request.email());
        String username = RegistrationServiceImpl.normalizeUsername(request.username());
        String documentNumber = RegistrationServiceImpl.normalizeDocument(request.documentNumber());
        checkUniqueness(email, username, request, documentNumber);

        String uid = identityProvider.createUser(email, request.password());
        try {
            Account saved = provisioner.complete(uid, new AdministratorProvisioner.NewAdministrator(email, username,
                request.documentType(), documentNumber, request.birthDate()), AUDIT_ACTION, actorId, ip);
            return new AdministratorResponse(saved.getId(), saved.getEmail(), saved.getUsername(), saved.getStatus());
        } catch (DataIntegrityViolationException e) {
            // Two requests can race past the pre-check; the UNIQUE constraints decide (the user is already undone).
            throw new ConflictException(RegistrationServiceImpl.conflictMessage(e));
        }
    }

    private long requireActiveAdministrator(String actorUid) {
        Account actor = readOnly.execute(status -> accounts.findByFirebaseUid(actorUid)
            .filter(a -> a.getStatus() == AccountStatus.ACTIVE
                && AdministratorProvisioner.ADMIN_ROLE.equals(a.getRole().getName()))
            .orElse(null));
        if (actor == null) {
            throw new AccessDeniedException("The caller is not an active administrator");
        }
        return actor.getId();
    }

    private void checkUniqueness(String email, String username, CreateAdministratorRequest request,
                                 String documentNumber) {
        if (accounts.existsByEmail(email)) {
            throw new ConflictException("Email already registered");
        }
        if (accounts.existsByUsername(username)) {
            throw new ConflictException("Username already taken");
        }
        if (accounts.existsByRole_NameAndDocumentTypeAndDocumentNumber(AdministratorProvisioner.ADMIN_ROLE,
                request.documentType(), documentNumber)) {
            throw new ConflictException("Document already registered");
        }
    }
}
