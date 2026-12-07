package co.fixgo.access.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.fixgo.access.client.CredentialVerifier;
import co.fixgo.access.client.fake.FakeIdentityProvider;
import co.fixgo.access.dto.LoginRequest;
import co.fixgo.access.exception.ExternalServiceException;
import co.fixgo.access.exception.InvalidCredentialsException;
import co.fixgo.access.model.Account;
import co.fixgo.access.model.DocumentType;
import co.fixgo.access.policy.LoginLockPolicy;
import co.fixgo.access.repository.AccountRepository;
import co.fixgo.access.repository.AuditLogRepository;
import co.fixgo.access.repository.LoginAttemptRepository;
import co.fixgo.access.repository.RoleRepository;
import co.fixgo.access.service.LoginService;
import co.fixgo.access.service.LoginService.AuthenticatedLogin;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Against the real MySQL (development database). Not transactional on purpose: the lock relies on committed rows
 * and row locks. Each test uses its own account and removes it; audit records stay (audit_log is insert-only).
 */
@SpringBootTest
class LoginServiceImplTest {

    private static final String PASSWORD = "claveSegura1";
    private static final String WRONG = "claveErrada1";
    private static final String IP = "203.0.113.7";
    private static final String AGENT = "FixGo-Test/1.0";

    @Autowired LoginService wiredService;
    @Autowired AccountRepository accounts;
    @Autowired RoleRepository roles;
    @Autowired LoginAttemptRepository attempts;
    @Autowired AuditLogRepository audit;
    @Autowired LoginLockPolicy policy;
    @Autowired PlatformTransactionManager transactions;
    @Autowired JdbcTemplate jdbc;

    private final FakeIdentityProvider identity = new FakeIdentityProvider();
    private final MutableClock clock = new MutableClock();
    private LoginService service;
    private String email;
    private Long accountId;

    @BeforeEach
    void createAccount() {
        service = serviceWith(identity);
        String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        email = "login-" + tag + "@example.com";
        String uid = identity.createUser(email, PASSWORD);
        accountId = accounts.save(Account.builder()
            .firebaseUid(uid).email(email).username("l" + tag)
            .documentType(DocumentType.CC).documentNumber(tag)
            .birthDate(LocalDate.of(1990, 1, 1)).role(roles.findByName("CLIENT").orElseThrow())
            .dataConsentAt(Instant.now()).dataPolicyVersion("1.0").build()).getId();
    }

    @AfterEach
    void removeAccount() {
        jdbc.update("delete from login_attempts where account_id = ?", accountId);
        jdbc.update("delete from accounts where id = ?", accountId);
    }

    private LoginService serviceWith(CredentialVerifier verifier) {
        return new LoginServiceImpl(accounts, attempts, audit, verifier, policy, clock, transactions);
    }

    private AuthenticatedLogin login(String password) {
        return service.authenticate(new LoginRequest(email, password, false), IP, AGENT);
    }

    private void fail(int times) {
        for (int i = 0; i < times; i++) {
            assertThatThrownBy(() -> login(WRONG)).isInstanceOf(InvalidCredentialsException.class);
        }
    }

    private Account account() {
        return accounts.findById(accountId).orElseThrow();
    }

    private long recorded(boolean success) {
        return jdbc.queryForObject("select count(*) from login_attempts where account_id = ? and success = ?",
            Long.class, accountId, success);
    }

    private long audited(String action, String result) {
        return jdbc.queryForObject("select count(*) from audit_log where user_id = ? and action = ? and result = ?",
            Long.class, accountId, action, result);
    }

    @Test
    void aSuccessfulLoginReturnsTheSessionAndRecordsDateIpAndUserAgent() {
        AuthenticatedLogin result = service.authenticate(
            new LoginRequest("  " + email.toUpperCase() + " ", PASSWORD, false), IP, AGENT);

        assertThat(result.accountId()).isEqualTo(accountId);
        assertThat(result.session().uid()).isEqualTo(account().getFirebaseUid());
        var row = jdbc.queryForMap("select * from login_attempts where account_id = ?", accountId);
        assertThat(row.get("email")).isEqualTo(email);
        assertThat(row.get("ip")).isEqualTo(IP);
        assertThat(row.get("user_agent")).isEqualTo(AGENT);
        assertThat(row.get("created_at")).isNotNull();
        assertThat(audited("LOGIN", "SUCCESS")).isEqualTo(1);
    }

    @Test
    void theFifthConsecutiveFailureLocksForFifteenMinutes() {
        fail(5);

        assertThat(account().getFailedAttempts()).isEqualTo(5);
        assertThat(account().getLockedUntil()).isEqualTo(clock.instant().plus(Duration.ofMinutes(15)));
        assertThat(audited("ACCOUNT_LOCKED", "SUCCESS")).isEqualTo(1);

        clock.advance(Duration.ofMinutes(14));
        assertThatThrownBy(() -> login(PASSWORD)).isInstanceOf(InvalidCredentialsException.class)
            .hasMessage("Invalid email or password");
        assertThat(recorded(false)).isEqualTo(6);
        assertThat(audited("LOGIN", "FAILURE")).isEqualTo(6);

        clock.advance(Duration.ofMinutes(1));
        login(PASSWORD);
        assertThat(account().getFailedAttempts()).isZero();
        assertThat(account().getLockedUntil()).isNull();
    }

    @Test
    void attemptsWhileLockedDoNotExtendTheLockNorReachTheProvider() {
        fail(5);
        Instant lockedUntil = account().getLockedUntil();
        identity.failNextCallWith(new ExternalServiceException("must not be called"));
        clock.advance(Duration.ofMinutes(10));

        fail(3);

        assertThat(account().getLockedUntil()).isEqualTo(lockedUntil);
        assertThat(account().getFailedAttempts()).isEqualTo(5);
    }

    @Test
    void oneFailureAfterTheLockExpiresDoesNotLockAgain() {
        fail(5);
        clock.advance(Duration.ofMinutes(15));

        fail(1);

        assertThat(account().getFailedAttempts()).isEqualTo(1);
        assertThat(account().isLocked(clock.instant())).isFalse();
        login(PASSWORD);
    }

    @Test
    void aSuccessfulLoginBreaksTheConsecutiveCount() {
        fail(4);
        login(PASSWORD);
        fail(4);

        assertThat(account().isLocked(clock.instant())).isFalse();
        assertThat(recorded(true)).isEqualTo(1);
        assertThat(recorded(false)).isEqualTo(8);
    }

    @Test
    void aProviderFailureIsRecordedButDoesNotCount() {
        identity.failNextCallWith(new ExternalServiceException("firebase timed out"));

        assertThatThrownBy(() -> login(PASSWORD)).isInstanceOf(ExternalServiceException.class);

        assertThat(account().getFailedAttempts()).isZero();
        assertThat(recorded(false)).isEqualTo(1);
    }

    @Test
    void anUnknownEmailGetsTheSameAnswerAndIsRecordedWithoutAccount() {
        String unknown = "x".repeat(300) + UUID.randomUUID() + "@example.com";
        String stored = unknown.substring(0, 254);
        try {
            assertThatThrownBy(() -> service.authenticate(
                    new LoginRequest(unknown, WRONG, false), " ", "a".repeat(499) + "😀"))
                .isInstanceOf(InvalidCredentialsException.class).hasMessage("Invalid email or password");

            var row = jdbc.queryForMap("select * from login_attempts where email = ?", stored);
            assertThat(row.get("account_id")).isNull();
            assertThat(row.get("ip")).isEqualTo("unknown");
            assertThat(row.get("user_agent")).isEqualTo("a".repeat(499));
        } finally {
            jdbc.update("delete from login_attempts where email = ?", stored);
        }
    }

    @Test
    void aSessionOfAnotherProviderUserIsRefused() {
        service = serviceWith((who, password) ->
            java.util.Optional.of(new CredentialVerifier.IdentitySession("other-uid", "i", "r", 3600)));

        fail(1);

        assertThat(account().getFailedAttempts()).isEqualTo(1);
    }

    @Test
    void aRightPasswordIsRefusedIfTheAccountGotLockedWhileTheProviderAnswered() {
        service = serviceWith((who, password) -> {
            Account locked = account();
            for (int i = 0; i < 5; i++) {
                locked.registerFailedAttempt(5, Duration.ofMinutes(15), clock.instant());
            }
            accounts.save(locked);
            return identity.verify(who, password);
        });

        assertThatThrownBy(() -> login(PASSWORD)).isInstanceOf(InvalidCredentialsException.class);

        assertThat(recorded(false)).isEqualTo(1);
        assertThat(recorded(true)).isZero();
    }

    @Test
    void simultaneousFailuresAreAllCountedAndNeverPassTheLimit() throws Exception {
        int threads = 8;
        CountDownLatch inProvider = new CountDownLatch(threads);
        AtomicInteger asked = new AtomicInteger();
        // All attempts pass the first lock check before any of them is settled.
        service = serviceWith((who, password) -> {
            asked.incrementAndGet();
            inProvider.countDown();
            try {
                inProvider.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return identity.verify(who, password);
        });
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> fail(1)));
            }
            for (Future<?> result : results) {
                result.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(asked.get()).isEqualTo(threads);
        assertThat(account().getFailedAttempts()).isEqualTo(5);
        assertThat(recorded(false)).isEqualTo(threads);
        assertThat(audited("ACCOUNT_LOCKED", "SUCCESS")).isEqualTo(1);
    }

    @Test
    void theApplicationWiresTheService() {
        assertThat(wiredService).isInstanceOf(LoginServiceImpl.class);
    }

    /** Starts now, whole microseconds (the precision of DATETIME(6)), and only moves when told. */
    private static final class MutableClock extends Clock {

        private Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
