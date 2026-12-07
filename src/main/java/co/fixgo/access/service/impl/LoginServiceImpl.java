package co.fixgo.access.service.impl;

import co.fixgo.access.client.CredentialVerifier;
import co.fixgo.access.client.CredentialVerifier.IdentitySession;
import co.fixgo.access.dto.LoginRequest;
import co.fixgo.access.exception.InvalidCredentialsException;
import co.fixgo.access.model.Account;
import co.fixgo.access.model.AuditLog;
import co.fixgo.access.model.LoginAttempt;
import co.fixgo.access.policy.LoginLockPolicy;
import co.fixgo.access.repository.AccountRepository;
import co.fixgo.access.repository.AuditLogRepository;
import co.fixgo.access.repository.LoginAttemptRepository;
import co.fixgo.access.service.LoginService;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The identity provider is asked outside any transaction. The outcome is then settled in one short transaction
 * with the account row locked: counter, attempt history and audit change together, and simultaneous attempts are
 * decided one after another. The exception is thrown after the commit, so a failure is never rolled back.
 */
@Service
public class LoginServiceImpl implements LoginService {

    static final String AUDIT_MODULE = "AUTH";
    static final String AUDIT_ACTION = "LOGIN";
    static final String LOCKED_ACTION = "ACCOUNT_LOCKED";
    static final String UNKNOWN_IP = "unknown";
    private static final int EMAIL_MAX = 254;
    private static final int IP_MAX = 45;
    private static final int USER_AGENT_MAX = 500;

    private final AccountRepository accounts;
    private final LoginAttemptRepository attempts;
    private final AuditLogRepository audit;
    private final CredentialVerifier credentials;
    private final LoginLockPolicy policy;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public LoginServiceImpl(AccountRepository accounts, LoginAttemptRepository attempts, AuditLogRepository audit,
                            CredentialVerifier credentials, LoginLockPolicy policy, Clock clock,
                            PlatformTransactionManager transactionManager) {
        this.accounts = accounts;
        this.attempts = attempts;
        this.audit = audit;
        this.credentials = credentials;
        this.policy = policy;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    public AuthenticatedLogin authenticate(LoginRequest request, String ip, String userAgent) {
        String email = request.email().strip().toLowerCase(Locale.ROOT);
        Origin origin = new Origin(truncate(email, EMAIL_MAX),
            ip == null || ip.isBlank() ? UNKNOWN_IP : truncate(ip, IP_MAX), truncate(userAgent, USER_AGENT_MAX));
        Optional<Account> account = accounts.findByEmail(email);

        // While locked the provider is not even asked.
        if (account.filter(found -> found.isLocked(clock.instant())).isPresent()) {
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
        if (!Boolean.TRUE.equals(transaction.execute(status -> settle(accountId, session, origin)))) {
            throw new InvalidCredentialsException();
        }
        return new AuthenticatedLogin(accountId, session.orElseThrow());
    }

    /** @return whether the login is accepted */
    private boolean settle(Long accountId, Optional<IdentitySession> session, Origin origin) {
        Account account = accounts.findByIdForUpdate(accountId).orElseThrow(InvalidCredentialsException::new);
        Instant now = clock.instant();
        // Locked by other attempts while this one waited for the provider: refused even with the right password.
        if (account.isLocked(now)) {
            record(accountId, origin, false);
            return false;
        }
        if (session.filter(found -> found.uid().equals(account.getFirebaseUid())).isEmpty()) {
            account.registerFailedAttempt(policy.maxFailedAttempts(), policy.lockDuration(), now);
            record(accountId, origin, false);
            if (account.isLocked(now)) {
                audit.save(new AuditLog(accountId, LOCKED_ACTION, AUDIT_MODULE, "SUCCESS", origin.ip()));
            }
            return false;
        }
        account.resetFailedAttempts();
        record(accountId, origin, true);
        return true;
    }

    private void recordFailure(Long accountId, Origin origin) {
        transaction.executeWithoutResult(status -> record(accountId, origin, false));
    }

    /** Attempt history (RF1.2, RNF-18) and audit of the access (RNF-21). Runs inside a transaction. */
    private void record(Long accountId, Origin origin, boolean success) {
        attempts.save(new LoginAttempt(accountId, origin.email(), origin.ip(), origin.userAgent(), success));
        audit.save(new AuditLog(accountId, AUDIT_ACTION, AUDIT_MODULE, success ? "SUCCESS" : "FAILURE", origin.ip()));
    }

    /** Cuts to the column size without splitting a surrogate pair. */
    private static String truncate(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, Character.isHighSurrogate(value.charAt(max - 1)) ? max - 1 : max);
    }

    private record Origin(String email, String ip, String userAgent) {
    }
}
