package co.fixgo.access.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.fixgo.access.client.fake.FakeIdentityProvider;
import co.fixgo.access.config.AdminSeedProperties;
import co.fixgo.access.exception.ExternalServiceException;
import co.fixgo.access.model.Account;
import co.fixgo.access.model.AccountStatus;
import co.fixgo.access.model.AuditLog;
import co.fixgo.access.model.DocumentType;
import co.fixgo.access.model.Role;
import co.fixgo.access.policy.RegistrationPolicy;
import co.fixgo.access.repository.AccountRepository;
import co.fixgo.access.repository.AuditLogRepository;
import co.fixgo.access.repository.RoleRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AdminSeederTest {

    private static final Instant NOW = Instant.parse("2026-12-09T15:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final String PASSWORD = "claveAdmin123";

    @Mock AccountRepository accounts;
    @Mock RoleRepository roles;
    @Mock AuditLogRepository audit;
    @Mock PlatformTransactionManager transactionManager;

    private FakeIdentityProvider identity;

    @BeforeEach
    void setUp() {
        identity = new FakeIdentityProvider();
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        Role admin = org.springframework.beans.BeanUtils.instantiateClass(Role.class);
        ReflectionTestUtils.setField(admin, "name", "ADMIN");
        when(roles.findByName("ADMIN")).thenReturn(Optional.of(admin));
        when(accounts.saveAndFlush(any(Account.class))).thenAnswer(inv -> {
            Account a = inv.getArgument(0);
            ReflectionTestUtils.setField(a, "id", 7L);
            return a;
        });
    }

    private AdminSeeder seeder(AdminSeedProperties properties) {
        return seeder(properties, identity, identity);
    }

    private AdminSeeder seeder(AdminSeedProperties properties, co.fixgo.access.client.IdentityProvider provider,
                               co.fixgo.access.client.CredentialVerifier verifier) {
        RegistrationPolicy policy = new RegistrationPolicy(CLOCK, "1.0");
        return new AdminSeeder(properties, policy, accounts, provider, verifier,
            new AdministratorProvisioner(roles, accounts, audit, provider, policy, CLOCK, transactionManager));
    }

    private static AdminSeedProperties valid() {
        return new AdminSeedProperties("  Admin@Example.com ", PASSWORD, " admin ", "cc", "1000 000 001", "1985-03-02");
    }

    private static AdminSeedProperties with(String email, String password, String username, String type,
                                            String number, String birth) {
        return new AdminSeedProperties(email, password, username, type, number, birth);
    }

    @Test
    void doesNothingWhenNothingIsConfigured() {
        AdminSeeder.Outcome outcome = seeder(with("", null, " ", "", "", "")).seed();

        assertThat(outcome).isEqualTo(AdminSeeder.Outcome.NOT_CONFIGURED);
        assertThat(identity.size()).isZero();
        verify(accounts, never()).saveAndFlush(any());
    }

    @Test
    void createsTheVerifiedActiveAdministratorWithTheRoleInTheTokenAndAnAuditRecord() {
        AdminSeeder.Outcome outcome = seeder(valid()).seed();

        assertThat(outcome).isEqualTo(AdminSeeder.Outcome.CREATED);
        ArgumentCaptor<Account> saved = ArgumentCaptor.forClass(Account.class);
        verify(accounts).saveAndFlush(saved.capture());
        Account account = saved.getValue();
        assertThat(account.getEmail()).isEqualTo("admin@example.com");
        assertThat(account.getUsername()).isEqualTo("admin");
        assertThat(account.getDocumentType()).isEqualTo(DocumentType.CC);
        assertThat(account.getDocumentNumber()).isEqualTo("1000000001");
        assertThat(account.getBirthDate()).isEqualTo(LocalDate.of(1985, 3, 2));
        assertThat(account.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(account.getDataConsentAt()).isEqualTo(NOW);
        assertThat(account.getDataPolicyVersion()).isEqualTo("1.0");
        assertThat(account.getRole().getName()).isEqualTo("ADMIN");

        String uid = account.getFirebaseUid();
        assertThat(identity.roleOf(uid)).isEqualTo("ADMIN");
        // The email is verified: the administrator can log in at once.
        assertThat(identity.verify("admin@example.com", PASSWORD)).get()
            .satisfies(session -> assertThat(session.emailVerified()).isTrue());

        ArgumentCaptor<AuditLog> auditCaptor = ArgumentCaptor.forClass(AuditLog.class);
        verify(audit).save(auditCaptor.capture());
        assertThat(auditCaptor.getValue().getAction()).isEqualTo("ADMIN_SEEDED");
        assertThat(auditCaptor.getValue().getUserId()).isEqualTo(7L);
        assertThat(auditCaptor.getValue().getIp()).isNull();
    }

    @Test
    void runningItAgainDoesNotCreateAnythingMore() {
        when(accounts.existsByEmail("admin@example.com")).thenReturn(true);

        assertThat(seeder(valid()).seed()).isEqualTo(AdminSeeder.Outcome.ALREADY_EXISTS);
        assertThat(identity.size()).isZero();
        verify(accounts, never()).saveAndFlush(any());
    }

    @Test
    void aHalfConfiguredAdministratorStopsTheStartupNamingTheMissingVariablesOnly() {
        AdminSeedProperties half = with("admin@example.com", PASSWORD, "", "CC", "", "1985-03-02");

        assertThatThrownBy(() -> seeder(half).seed()).isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("ADMIN_SEED_USERNAME").hasMessageContaining("ADMIN_SEED_DOCUMENT_NUMBER")
            .hasMessageNotContaining(PASSWORD).hasMessageNotContaining("admin@example.com");
    }

    @Test
    void anInvalidValueStopsTheStartupWithoutQuotingIt() {
        String[][] cases = {
            {"not-an-email", PASSWORD, "admin", "CC", "1", "1985-03-02", "ADMIN_SEED_EMAIL"},
            {"a@example.com", "short1", "admin", "CC", "1", "1985-03-02", "ADMIN_SEED_PASSWORD"},
            {"a@example.com", "onlyletters", "admin", "CC", "1", "1985-03-02", "ADMIN_SEED_PASSWORD"},
            {"a@example.com", PASSWORD, "ad", "CC", "1", "1985-03-02", "ADMIN_SEED_USERNAME"},
            {"a@example.com", PASSWORD, "ad min", "CC", "1", "1985-03-02", "ADMIN_SEED_USERNAME"},
            {"a@example.com", PASSWORD, "admin", "TI", "1", "1985-03-02", "ADMIN_SEED_DOCUMENT_TYPE"},
            {"a@example.com", PASSWORD, "admin", "CC", "1", "02/03/1985", "ADMIN_SEED_BIRTH_DATE"},
            {"a@example.com", PASSWORD, "admin", "CC", "1", "2015-03-02", "ADMIN_SEED_BIRTH_DATE"},
        };
        for (String[] c : cases) {
            AdminSeedProperties properties = with(c[0], c[1], c[2], c[3], c[4], c[5]);
            assertThatThrownBy(() -> seeder(properties).seed()).as(c[6]).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(c[6]).hasMessageNotContaining(c[1]);
        }
        assertThat(identity.size()).isZero();
    }

    @Test
    void aUsernameOrDocumentOfAnotherAccountStopsTheStartup() {
        when(accounts.existsByUsername("admin")).thenReturn(true);
        assertThatThrownBy(() -> seeder(valid()).seed()).isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("ADMIN_SEED_USERNAME");

        when(accounts.existsByUsername("admin")).thenReturn(false);
        when(accounts.existsByRole_NameAndDocumentTypeAndDocumentNumber("ADMIN", DocumentType.CC, "1000000001"))
            .thenReturn(true);
        assertThatThrownBy(() -> seeder(valid()).seed()).isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("document");
        assertThat(identity.size()).isZero();
    }

    @Test
    void whenTheIdentityProviderNeverAnswersNothingIsCreatedAndTheStartupGoesOn() {
        co.fixgo.access.client.IdentityProvider down = org.mockito.Mockito.mock(co.fixgo.access.client.IdentityProvider.class);
        when(down.createUser(any(), any())).thenThrow(new ExternalServiceException("down"));
        AdminSeeder seeder = seeder(valid(), down, identity);

        assertThat(seeder.seed()).isEqualTo(AdminSeeder.Outcome.FAILED);
        verify(down, org.mockito.Mockito.times(AdminSeeder.CREATE_ATTEMPTS)).createUser(any(), any());
        verify(accounts, never()).saveAndFlush(any());
    }

    @Test
    void aSlowFirstCallIsTriedAgain() {
        identity.failNextCallWith(new ExternalServiceException("cold start"));

        assertThat(seeder(valid()).seed()).isEqualTo(AdminSeeder.Outcome.CREATED);
        assertThat(identity.size()).isEqualTo(1);
    }

    @Test
    void anUnexpectedFailureOfTheProviderIsNotTriedAgain() {
        identity.failNextCallWith(new IllegalStateException("bug"));

        assertThat(seeder(valid()).seed()).isEqualTo(AdminSeeder.Outcome.FAILED);
        assertThat(identity.size()).isZero();
    }

    @Test
    void anIdentityUserLeftByATimedOutAttemptWithTheSamePasswordIsAdopted() {
        String uid = identity.createUser("admin@example.com", PASSWORD);

        assertThat(seeder(valid()).seed()).isEqualTo(AdminSeeder.Outcome.CREATED);

        assertThat(identity.size()).isEqualTo(1);
        assertThat(identity.roleOf(uid)).isEqualTo("ADMIN");
        assertThat(identity.verify("admin@example.com", PASSWORD).orElseThrow().emailVerified()).isTrue();
        ArgumentCaptor<Account> saved = ArgumentCaptor.forClass(Account.class);
        verify(accounts).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getFirebaseUid()).isEqualTo(uid);
    }

    @Test
    void ifTheLeftoverCannotBeCheckedNothingIsDoneAndTheStartupGoesOn() {
        identity.createUser("admin@example.com", PASSWORD);
        co.fixgo.access.client.CredentialVerifier broken = org.mockito.Mockito.mock(co.fixgo.access.client.CredentialVerifier.class);
        when(broken.verify(any(), any())).thenThrow(new ExternalServiceException("down"));
        AdminSeeder seeder = seeder(valid(), identity, broken);

        assertThat(seeder.seed()).isEqualTo(AdminSeeder.Outcome.FAILED);
        verify(accounts, never()).saveAndFlush(any());
    }

    @Test
    void anIdentityUserWithoutAccountIsReportedNotTouched() {
        identity.createUser("admin@example.com", "otraClave99");

        assertThat(seeder(valid()).seed()).isEqualTo(AdminSeeder.Outcome.FAILED);
        assertThat(identity.size()).isEqualTo(1);
        verify(accounts, never()).saveAndFlush(any());
    }

    @Test
    void ifSavingTheAccountFailsTheIdentityUserIsDeleted() {
        when(accounts.saveAndFlush(any(Account.class))).thenThrow(new IllegalStateException("database down"));

        assertThat(seeder(valid()).seed()).isEqualTo(AdminSeeder.Outcome.FAILED);
        assertThat(identity.size()).isZero();
    }

    @Test
    void ifTheRoleIsMissingNothingStaysBehind() {
        when(roles.findByName("ADMIN")).thenReturn(Optional.empty());

        assertThat(seeder(valid()).seed()).isEqualTo(AdminSeeder.Outcome.FAILED);
        assertThat(identity.size()).isZero();
    }

    @Test
    void ifAnotherInstanceSavedItFirstItIsNotAnError() {
        when(accounts.saveAndFlush(any(Account.class))).thenAnswer(inv -> {
            when(accounts.existsByEmail("admin@example.com")).thenReturn(true);
            throw new DataIntegrityViolationException("uq_accounts_email");
        });

        assertThat(seeder(valid()).seed()).isEqualTo(AdminSeeder.Outcome.ALREADY_EXISTS);
        assertThat(identity.size()).isZero();
    }

    @Test
    void ifTheIdentityUserCannotBeDeletedAfterAFailureItIsLoggedAndTheOutcomeIsFailed() {
        when(accounts.saveAndFlush(any(Account.class))).thenAnswer(inv -> {
            identity.failNextCallWith(new ExternalServiceException("down"));
            throw new IllegalStateException("database down");
        });

        assertThat(seeder(valid()).seed()).isEqualTo(AdminSeeder.Outcome.FAILED);
    }

    @Test
    void runDelegatesToSeed() {
        seeder(with("", "", "", "", "", "")).run(null);
        verify(accounts, never()).saveAndFlush(any());
    }

    @Test
    void thePropertiesNeverShowTheirValues() {
        assertThat(valid().toString()).doesNotContain(PASSWORD).doesNotContain("example.com").doesNotContain("admin");
    }
}
