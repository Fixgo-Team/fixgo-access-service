package co.fixgo.access.service.impl;

import co.fixgo.access.client.IdentityUserLock;
import co.fixgo.access.model.Account;
import co.fixgo.access.model.AuditLog;
import co.fixgo.access.repository.AccountRepository;
import co.fixgo.access.repository.AuditLogRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Keeps the identity provider in step with the login lock stored in the database (RNF-18): disables the user while
 * the account is locked and enables it once the lock is over. The state is in the account row, so it survives a
 * restart (RNF-29). The provider is called outside any transaction; a failure is retried on the next run, with no
 * limit, so that no user stays disabled.
 */
@Service
public class AccountLockSynchronizer {

    private static final Logger log = LoggerFactory.getLogger(AccountLockSynchronizer.class);

    static final String UNLOCKED_ACTION = "ACCOUNT_UNLOCKED";
    static final int BATCH_SIZE = 50;

    private final AccountRepository accounts;
    private final AuditLogRepository audit;
    private final IdentityUserLock identity;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public AccountLockSynchronizer(AccountRepository accounts, AuditLogRepository audit, IdentityUserLock identity,
                                   Clock clock, PlatformTransactionManager transactionManager) {
        this.accounts = accounts;
        this.audit = audit;
        this.identity = identity;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /** Disables the user of a newly locked account. Never throws: what fails is left for {@link #runOnce()}. */
    public void disable(Long accountId, String uid) {
        try {
            identity.disableUser(uid);
            transaction.executeWithoutResult(status -> accounts.findByIdForUpdate(accountId)
                .ifPresent(account -> account.confirmProviderDisabled(clock.instant())));
        } catch (RuntimeException e) {
            log.error("User of locked account {} could not be disabled, it will be retried: {}", accountId,
                e.getClass().getSimpleName());
        }
    }

    /** Processes the pending accounts and returns how many it looked at. */
    public int runOnce() {
        Instant now = clock.instant();
        List<Account> pending = accounts.findPendingProviderSync(now, Limit.of(BATCH_SIZE));
        for (Account account : pending) {
            if (account.isLocked(now)) {
                disable(account.getId(), account.getFirebaseUid());
            } else {
                enable(account.getId(), account.getFirebaseUid());
            }
        }
        return pending.size();
    }

    private void enable(Long accountId, String uid) {
        try {
            identity.enableUser(uid);
            transaction.executeWithoutResult(status -> accounts.findByIdForUpdate(accountId)
                .filter(account -> !account.isLocked(clock.instant()))
                .ifPresent(account -> {
                    account.confirmProviderEnabled();
                    audit.save(new AuditLog(accountId, UNLOCKED_ACTION, LoginServiceImpl.AUDIT_MODULE, "SUCCESS",
                        null));
                }));
        } catch (RuntimeException e) {
            log.error("User of account {} could not be enabled, it will be retried: {}", accountId,
                e.getClass().getSimpleName());
        }
    }
}
