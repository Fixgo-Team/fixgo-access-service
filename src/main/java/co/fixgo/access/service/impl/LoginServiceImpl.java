package co.fixgo.access.service.impl;

import co.fixgo.access.client.CredentialVerifier;
import co.fixgo.access.client.CredentialVerifier.IdentitySession;
import co.fixgo.access.dto.LoginRequest;
import co.fixgo.access.dto.LoginResponse;
import co.fixgo.access.exception.BusinessException;
import co.fixgo.access.exception.InvalidCredentialsException;
import co.fixgo.access.exception.TooManyAttemptsException;
import co.fixgo.access.mapper.AccountMapper;
import co.fixgo.access.model.Account;
import co.fixgo.access.model.AccountStatus;
import co.fixgo.access.model.AuditLog;
import co.fixgo.access.model.LoginAttempt;
import co.fixgo.access.policy.AccountAccessPolicy;
import co.fixgo.access.policy.LoginLockPolicy;
import co.fixgo.access.repository.AccountRepository;
import co.fixgo.access.repository.AuditLogRepository;
import co.fixgo.access.repository.LoginAttemptRepository;
import co.fixgo.access.service.LoginRateLimiter;
import co.fixgo.access.service.LoginService;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The per-IP limit goes first. The identity provider is asked outside any transaction. The outcome is then settled in one short transaction
 * with the account row locked: counter, attempt history and audit change together, and simultaneous attempts are
 * decided one after another. The exception is thrown after the commit, so a failure is never rolled back. A new lock
 * is then applied in the identity provider too (RNF-18).
 */
@Service
public class LoginServiceImpl implements LoginService {

    static final String AUDIT_MODULE = "AUTH";
    static final String AUDIT_ACTION = "LOGIN";
    static final String LOCKED_ACTION = "ACCOUNT_LOCKED";
    static final String ACTIVATED_ACTION = "ACCOUNT_ACTIVATED";
    static final String UNKNOWN_IP = "unknown";
    private static final int EMAIL_MAX = 254;
    private static final int IP_MAX = 45;
    private static final int USER_AGENT_MAX = 500;

    private final AccountRepository accounts;
    private final LoginAttemptRepository attempts;
    private final AuditLogRepository audit;
    private final CredentialVerifier credentials;
    private final LoginLockPolicy lockPolicy;
    private final AccountAccessPolicy accessPolicy;
    private final LoginRateLimiter rateLimiter;
    private final AccountMapper mapper;
    private final AccountLockSynchronizer lockSynchronizer;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public LoginServiceImpl(AccountRepository accounts, LoginAttemptRepository attempts, AuditLogRepository audit,
                            CredentialVerifier credentials, LoginLockPolicy lockPolicy,
                            AccountAccessPolicy accessPolicy, LoginRateLimiter rateLimiter, AccountMapper mapper,
                            AccountLockSynchronizer lockSynchronizer, Clock clock,
                            PlatformTransactionManager transactionManager) {
        this.accounts = accounts;
        this.attempts = attempts;
        this.audit = audit;
        this.credentials = credentials;
        this.lockPolicy = lockPolicy;
        this.accessPolicy = accessPolicy;
        this.rateLimiter = rateLimiter;
        this.mapper = mapper;
        this.lockSynchronizer = lockSynchronizer;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    public LoginResponse login(LoginRequest request, String ip, String userAgent) {
        String email = request.email().toLowerCase(Locale.ROOT);
        Origin origin = new Origin(truncate(email, EMAIL_MAX),
            ip == null || ip.isBlank() ? UNKNOWN_IP : truncate(ip, IP_MAX), truncate(userAgent, USER_AGENT_MAX), request.rememberMe());
        try {
            rateLimiter.acquire(origin.ip());
        } catch (TooManyAttemptsException e) {
            // A refused attempt is still an attempt (RF1.2), but it does not count towards the lock.
            recordFailure(accounts.findByEmail(email).map(Account::getId).orElse(null), origin);
            throw e;
        }
        Optional<Account> account = accounts.findByEmail(email);

        // While locked the provider is not even asked.
        if (account.filter(found -> found.isLoginBlocked(clock.instant())).isPresent()) {
            recordFailure(account.get().getId(), origin);
            throw new InvalidCredentialsException();
        }

        Optional<IdentitySession> session;
        try {
            session = credentials.verify(email, request.password());
        } catch (RuntimeException e) {
            // Recorded, but not a wrong password: it does not count towards the lock.
            recordFailure(account.map(Account::getId).orElse(null), origin);
            throw e;
        }

        if (account.isEmpty()) {
            recordFailure(null, origin);
            throw new InvalidCredentialsException();
        }
        Long accountId = account.get().getId();
        Outcome outcome = transaction.execute(status -> settle(accountId, session, origin));
        if (outcome.lockedUid() != null) {
            lockSynchronizer.disable(accountId, outcome.lockedUid());
        }
        if (outcome.refusal() != null) {
            throw outcome.refusal();
        }
        return outcome.response();
    }

    private Outcome settle(Long accountId, Optional<IdentitySession> session, Origin origin) {
        Account account = accounts.findByIdForUpdate(accountId).orElseThrow(InvalidCredentialsException::new);
        Instant now = clock.instant();
        // Locked by other attempts while this one waited for the provider: refused even with the right password.
        if (account.isLoginBlocked(now)) {
            record(accountId, origin, false);
            return Outcome.refused(new InvalidCredentialsException());
        }
        Optional<IdentitySession> own = session.filter(found -> found.uid().equals(account.getFirebaseUid()));
        if (own.isEmpty()) {
            account.registerFailedAttempt(lockPolicy.maxFailedAttempts(), lockPolicy.lockDuration(), now);
            record(accountId, origin, false);
            if (account.isLocked(now)) {
                audit(accountId, LOCKED_ACTION, "SUCCESS", origin);
                return new Outcome(null, new InvalidCredentialsException(), account.getFirebaseUid());
            }
            return Outcome.refused(new InvalidCredentialsException());
        }
        // The password is right, so the failures are no longer consecutive, whatever the account status.
        account.resetFailedAttempts();
        IdentitySession granted = own.get();
        Optional<BusinessException> refusal = accessPolicy.refusal(account.getStatus(), granted.emailVerified());
        if (refusal.isPresent()) {
            record(accountId, origin, false);
            return Outcome.refused(refusal.get());
        }
        if (account.getStatus() == AccountStatus.PENDING_VERIFICATION) {
            account.activate();
            audit(accountId, ACTIVATED_ACTION, "SUCCESS", origin);
        }
        record(accountId, origin, true);
        return new Outcome(new LoginResponse(granted.idToken(), granted.refreshToken(), granted.expiresInSeconds(),
            mapper.toResponse(account)), null, null);
    }

    private void recordFailure(Long accountId, Origin origin) {
        transaction.executeWithoutResult(status -> record(accountId, origin, false));
    }

    /** Attempt history (RF1.2, RNF-18) and audit of the access (RNF-21). Runs inside a transaction. */
    private void record(Long accountId, Origin origin, boolean success) {
        attempts.save(new LoginAttempt(accountId, origin.email(), origin.ip(), origin.userAgent(), success,
            origin.rememberMe()));
        audit(accountId, AUDIT_ACTION, success ? "SUCCESS" : "FAILURE", origin);
    }

    private void audit(Long accountId, String action, String result, Origin origin) {
        audit.save(new AuditLog(accountId, action, AUDIT_MODULE, result, origin.ip()));
    }

    /** Cuts to the column size without splitting a surrogate pair. */
    private static String truncate(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, Character.isHighSurrogate(value.charAt(max - 1)) ? max - 1 : max);
    }

    private record Origin(String email, String ip, String userAgent, boolean rememberMe) {
    }

    /**
     * What the transaction decided: a response or the reason to refuse, thrown once it has committed, and the user to
     * disable if this attempt locked the account.
     */
    private record Outcome(LoginResponse response, BusinessException refusal, String lockedUid) {

        static Outcome refused(BusinessException refusal) {
            return new Outcome(null, refusal, null);
        }
    }
}
