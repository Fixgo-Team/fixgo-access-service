package co.fixgo.access.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class AccountTest {

    private static final Instant NOW = Instant.parse("2026-12-06T10:00:00Z");

    private Account newAccount() {
        return Account.builder()
            .firebaseUid("uid").email("a@x.co").username("user")
            .documentType(DocumentType.CC).documentNumber("123")
            .birthDate(LocalDate.of(1990, 1, 1))
            .dataConsentAt(NOW).dataPolicyVersion("1.0")
            .build();
    }

    @Test
    void newAccountStartsPendingWithDefaults() {
        Account a = newAccount();
        assertThat(a.getStatus()).isEqualTo(AccountStatus.PENDING_VERIFICATION);
        assertThat(a.getLanguage()).isEqualTo(Language.ES);
        assertThat(a.getTheme()).isEqualTo(Theme.SYSTEM);
        assertThat(a.getFailedAttempts()).isZero();
        assertThat(a.isLocked(NOW)).isFalse();
    }

    @Test
    void locksOnlyAfterFifthConsecutiveFailure() {
        Account a = newAccount();
        for (int i = 0; i < 4; i++) {
            a.registerFailedAttempt(5, Duration.ofMinutes(15), NOW);
        }
        assertThat(a.isLocked(NOW)).isFalse();

        a.registerFailedAttempt(5, Duration.ofMinutes(15), NOW);
        assertThat(a.isLocked(NOW)).isTrue();
        assertThat(a.isLocked(NOW.plus(Duration.ofMinutes(14)))).isTrue();
        assertThat(a.isLocked(NOW.plus(Duration.ofMinutes(15)))).isFalse();
    }

    @Test
    void anExpiredLockStartsTheCountAgain() {
        Account a = newAccount();
        for (int i = 0; i < 5; i++) {
            a.registerFailedAttempt(5, Duration.ofMinutes(15), NOW);
        }
        Instant afterLock = NOW.plus(Duration.ofMinutes(15));

        a.registerFailedAttempt(5, Duration.ofMinutes(15), afterLock);

        assertThat(a.getFailedAttempts()).isEqualTo(1);
        assertThat(a.isLocked(afterLock)).isFalse();
        assertThat(a.getLockedUntil()).isNull();
    }

    @Test
    void aFailureDuringTheLockNeitherCountsNorExtendsIt() {
        Account a = newAccount();
        for (int i = 0; i < 5; i++) {
            a.registerFailedAttempt(5, Duration.ofMinutes(15), NOW);
        }

        a.registerFailedAttempt(5, Duration.ofMinutes(15), NOW.plus(Duration.ofMinutes(10)));

        assertThat(a.getFailedAttempts()).isEqualTo(5);
        assertThat(a.getLockedUntil()).isEqualTo(NOW.plus(Duration.ofMinutes(15)));
    }

    @Test
    void resetClearsCounterAndLock() {
        Account a = newAccount();
        for (int i = 0; i < 5; i++) {
            a.registerFailedAttempt(5, Duration.ofMinutes(15), NOW);
        }
        a.resetFailedAttempts();
        assertThat(a.getFailedAttempts()).isZero();
        assertThat(a.isLocked(NOW)).isFalse();
    }

    @Test
    void statusTransitions() {
        Account a = newAccount();
        a.activate();
        assertThat(a.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        a.deactivate();
        assertThat(a.getStatus()).isEqualTo(AccountStatus.DEACTIVATED);
        assertThat(a.canBeReactivatedByOwner()).isTrue();
        a.suspend("rule violation");
        assertThat(a.getStatus()).isEqualTo(AccountStatus.SUSPENDED);
        assertThat(a.getSuspensionReason()).isEqualTo("rule violation");
        assertThat(a.canBeReactivatedByOwner()).isFalse();
    }

    @Test
    void preferencesCanChange() {
        Account a = newAccount();
        a.changeLanguage(Language.EN);
        a.changeTheme(Theme.DARK);
        assertThat(a.getLanguage()).isEqualTo(Language.EN);
        assertThat(a.getTheme()).isEqualTo(Theme.DARK);
    }

    @Test
    void timestampsAreSetOnPersistAndUpdate() {
        Account a = newAccount();
        a.onCreate();
        assertThat(a.getCreatedAt()).isNotNull().isEqualTo(a.getUpdatedAt());
        a.onUpdate();
        assertThat(a.getUpdatedAt()).isAfterOrEqualTo(a.getCreatedAt());
    }
}
