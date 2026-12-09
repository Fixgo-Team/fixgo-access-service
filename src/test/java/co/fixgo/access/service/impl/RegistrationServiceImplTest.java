package co.fixgo.access.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.fixgo.access.client.ClientProfileGateway;
import co.fixgo.access.client.IdentityProvider;
import co.fixgo.access.client.VerificationEmailSender;
import co.fixgo.access.client.fake.FakeClientProfileGateway;
import co.fixgo.access.client.fake.FakeVerificationEmailSender;
import co.fixgo.access.client.fake.FakeIdentityProvider;
import co.fixgo.access.dto.RegisterRequest;
import co.fixgo.access.dto.RegisterResponse;
import co.fixgo.access.exception.BusinessRuleException;
import co.fixgo.access.exception.ConflictException;
import co.fixgo.access.exception.ExternalServiceException;
import co.fixgo.access.exception.ExternalServiceOutcomeUnknownException;
import co.fixgo.access.config.ProfileCleanupProperties;
import co.fixgo.access.service.ProfileCleanup;
import co.fixgo.access.service.ProfileCleanupQueue;
import java.time.Duration;
import co.fixgo.access.exception.FieldValidationException;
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
import java.util.List;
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
class RegistrationServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-06T15:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Mock AccountRepository accounts;
    @Mock RoleRepository roles;
    @Mock AuditLogRepository audit;
    @Mock PlatformTransactionManager transactionManager;

    private FakeIdentityProvider identity;
    private FakeClientProfileGateway clientProfiles;
    private FakeVerificationEmailSender emails;
    private RegistrationServiceImpl service;
    private ProfileCleanup cleaner;
    private final ProfileCleanupQueue queue = org.mockito.Mockito.mock(ProfileCleanupQueue.class);
    private Role clientRole;

    @BeforeEach
    void setUp() {
        identity = new FakeIdentityProvider();
        clientProfiles = new FakeClientProfileGateway();
        emails = new FakeVerificationEmailSender();
        cleaner = cleanerOf(clientProfiles);
        service = new RegistrationServiceImpl(new RegistrationPolicy(CLOCK, "1.0"), accounts, roles, audit,
            identity, clientProfiles, cleaner, emails, CLOCK, transactionManager);
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        clientRole = newRole("CLIENT");
        when(roles.findByName("CLIENT")).thenReturn(Optional.of(clientRole));
        when(accounts.saveAndFlush(any(Account.class))).thenAnswer(inv -> {
            Account a = inv.getArgument(0);
            ReflectionTestUtils.setField(a, "id", 42L);
            return a;
        });
    }

    /** Real cleaner over the given gateway: no waiting between retries, queue mocked. */
    private ProfileCleanup cleanerOf(ClientProfileGateway gateway) {
        return new ClientProfileCleaner(gateway, queue, new ProfileCleanupProperties(
            List.of(Duration.ofSeconds(2)), Duration.ofMinutes(10), 10,
            Duration.ofMinutes(1), Duration.ofHours(1), Duration.ofMinutes(1), true), d -> { });
    }

    private static Role newRole(String name) {
        Role role = org.springframework.beans.BeanUtils.instantiateClass(Role.class);
        ReflectionTestUtils.setField(role, "name", name);
        return role;
    }

    private static RegisterRequest request(String email, String username, String document) {
        return new RegisterRequest("Ana Perez", "3000000000", email, username, "claveSegura1",
            DocumentType.CC, document, LocalDate.of(1990, 5, 20), true, "1.0");
    }

    private AuditLog lastAudit() {
        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(audit, org.mockito.Mockito.atLeastOnce()).save(captor.capture());
        List<AuditLog> all = captor.getAllValues();
        return all.get(all.size() - 1);
    }

    @Test
    void registersTheAccountNormalizedAndAudited() {
        RegisterResponse response = service.register(
            request("  Ana.Perez@Example.COM ", " anap ", "1 000 000 000"), "10.0.0.1");

        assertThat(response.id()).isEqualTo(42L);
        assertThat(response.email()).isEqualTo("ana.perez@example.com");
        assertThat(response.username()).isEqualTo("anap");
        assertThat(response.status()).isEqualTo(AccountStatus.PENDING_VERIFICATION);
        assertThat(identity.size()).isEqualTo(1);
        assertThat(clientProfiles.contains(42L)).isTrue();
        assertThat(emails.sent()).hasSize(1);
        assertThat(emails.sent().get(0).recipient()).isEqualTo("ana.perez@example.com");

        ArgumentCaptor<Account> captor = ArgumentCaptor.forClass(Account.class);
        verify(accounts).saveAndFlush(captor.capture());
        Account saved = captor.getValue();
        assertThat(saved.getDocumentNumber()).isEqualTo("1000000000");
        assertThat(saved.getDocumentType()).isEqualTo(DocumentType.CC);
        assertThat(saved.getRole()).isSameAs(clientRole);
        assertThat(saved.getDataConsentAt()).isEqualTo(NOW);
        assertThat(saved.getDataPolicyVersion()).isEqualTo("1.0");
        assertThat(saved.getFirebaseUid()).startsWith("fake-uid-");

        AuditLog entry = lastAudit();
        assertThat(entry.getAction()).isEqualTo("REGISTER");
        assertThat(entry.getModule()).isEqualTo("AUTH");
        assertThat(entry.getResult()).isEqualTo("SUCCESS");
        assertThat(entry.getUserId()).isEqualTo(42L);
        assertThat(entry.getIp()).isEqualTo("10.0.0.1");
    }

    @Test
    void normalizationRules() {
        assertThat(RegistrationServiceImpl.normalizeEmail(" A@B.Co ")).isEqualTo("a@b.co");
        assertThat(RegistrationServiceImpl.normalizeUsername("  anap ")).isEqualTo("anap");
        assertThat(RegistrationServiceImpl.normalizeDocument(" 1 075 123\t456 ")).isEqualTo("1075123456");

        assertThatThrownBy(() -> RegistrationServiceImpl.normalizeUsername("ana p"))
            .isInstanceOf(FieldValidationException.class).hasMessageContaining("spaces");
        assertThatThrownBy(() -> RegistrationServiceImpl.normalizeUsername("  ab  "))
            .isInstanceOf(FieldValidationException.class).hasMessageContaining("size");
        assertThatThrownBy(() -> RegistrationServiceImpl.normalizeUsername("x".repeat(51)))
            .isInstanceOf(FieldValidationException.class);
        assertThatThrownBy(() -> RegistrationServiceImpl.normalizeDocument("   "))
            .isInstanceOf(FieldValidationException.class);
    }

    @Test
    void invalidUsernameCreatesNothingAndIsAudited() {
        assertThatThrownBy(() -> service.register(request("a@example.com", "ana p", "1000000000"), null))
            .isInstanceOf(FieldValidationException.class);
        assertThat(identity.size()).isZero();
        verify(accounts, never()).saveAndFlush(any());
        assertThat(lastAudit().getResult()).isEqualTo("FAILURE");
    }

    @Test
    void duplicatesAreRejectedPerFieldBeforeCreatingAnything() {
        when(accounts.existsByEmail("a@example.com")).thenReturn(true);
        assertThatThrownBy(() -> service.register(request("A@example.com", "anap", "1000000000"), null))
            .isInstanceOf(ConflictException.class).hasMessage("Email already registered");

        when(accounts.existsByEmail(anyString())).thenReturn(false);
        when(accounts.existsByUsername("anap")).thenReturn(true);
        assertThatThrownBy(() -> service.register(request("b@example.com", "anap", "1000000000"), null))
            .isInstanceOf(ConflictException.class).hasMessage("Username already taken");

        when(accounts.existsByUsername(anyString())).thenReturn(false);
        when(accounts.existsByRole_NameAndDocumentTypeAndDocumentNumber("CLIENT", DocumentType.CC, "1000000000"))
            .thenReturn(true);
        assertThatThrownBy(() -> service.register(request("c@example.com", "otro", "1 000 000 000"), null))
            .isInstanceOf(ConflictException.class).hasMessage("Document already registered");

        assertThat(identity.size()).isZero();
        verify(accounts, never()).saveAndFlush(any());
        assertThat(lastAudit().getResult()).isEqualTo("FAILURE");
        assertThat(lastAudit().getUserId()).isNull();
    }

    @Test
    void ruleViolationsStopBeforeAnyExternalCall() {
        RegisterRequest minor = new RegisterRequest("Ana", "3000000000", "a@example.com", "anap", "claveSegura1",
            DocumentType.CC, "1000000000", LocalDate.of(2015, 1, 1), true, "1.0");
        assertThatThrownBy(() -> service.register(minor, null)).isInstanceOf(BusinessRuleException.class);
        assertThat(identity.size()).isZero();
        assertThat(lastAudit().getResult()).isEqualTo("FAILURE");
    }

    @Test
    void identityProviderFailureSavesNothing() {
        identity.failNextCallWith(new ExternalServiceException("firebase timed out"));
        assertThatThrownBy(() -> service.register(request("a@example.com", "anap", "1000000000"), null))
            .isInstanceOf(ExternalServiceException.class);
        verify(accounts, never()).saveAndFlush(any());
        assertThat(lastAudit().getResult()).isEqualTo("FAILURE");
    }

    @Test
    void aRaceOnAUniqueConstraintIsAConflictAndTheIdentityUserIsRemoved() {
        when(accounts.saveAndFlush(any(Account.class))).thenThrow(new DataIntegrityViolationException("x",
            new RuntimeException("Duplicate entry 'a@example.com' for key 'accounts.uq_accounts_email'")));
        assertThatThrownBy(() -> service.register(request("a@example.com", "anap", "1000000000"), null))
            .isInstanceOf(ConflictException.class).hasMessage("Email already registered");
        assertThat(identity.size()).isZero();

        when(accounts.saveAndFlush(any(Account.class))).thenThrow(new DataIntegrityViolationException("x",
            new RuntimeException("Duplicate entry for key 'accounts.uq_accounts_username'")));
        assertThatThrownBy(() -> service.register(request("b@example.com", "anap", "1000000000"), null))
            .hasMessage("Username already taken");

        when(accounts.saveAndFlush(any(Account.class))).thenThrow(new DataIntegrityViolationException("x",
            new RuntimeException("Duplicate entry for key 'accounts.uq_accounts_document_role'")));
        assertThatThrownBy(() -> service.register(request("c@example.com", "otro", "1000000000"), null))
            .hasMessage("Document already registered");

        when(accounts.saveAndFlush(any(Account.class))).thenThrow(new DataIntegrityViolationException("x",
            new RuntimeException("some other constraint")));
        assertThatThrownBy(() -> service.register(request("d@example.com", "otro2", "1000000001"), null))
            .hasMessage("The account already exists");
        assertThat(identity.size()).isZero();
    }

    @Test
    void anyOtherSaveFailureRemovesTheIdentityUserAndKeepsTheOriginalError() {
        when(roles.findByName("CLIENT")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.register(request("a@example.com", "anap", "1000000000"), null))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("CLIENT");
        assertThat(identity.size()).isZero();
        assertThat(lastAudit().getResult()).isEqualTo("FAILURE");
    }

    @Test
    void aFailingCleanupOrAuditNeverHidesTheOriginalError() {
        IdentityProvider flaky = org.mockito.Mockito.mock(IdentityProvider.class);
        when(flaky.createUser(anyString(), anyString())).thenReturn("uid-1");
        org.mockito.Mockito.doThrow(new ExternalServiceException("down")).when(flaky).deleteUser("uid-1");
        RegistrationServiceImpl s = new RegistrationServiceImpl(new RegistrationPolicy(CLOCK, "1.0"), accounts,
            roles, audit, flaky, clientProfiles, cleaner, emails, CLOCK, transactionManager);
        when(accounts.saveAndFlush(any(Account.class))).thenThrow(new IllegalArgumentException("boom"));
        when(audit.save(any(AuditLog.class))).thenThrow(new IllegalStateException("audit down"));

        assertThatThrownBy(() -> s.register(request("a@example.com", "anap", "1000000000"), null))
            .isInstanceOf(IllegalArgumentException.class).hasMessage("boom");
        verify(flaky).deleteUser("uid-1");
    }

    @Test
    void thePasswordNeverReachesTheAccountOrTheAudit() {
        service.register(request("a@example.com", "anap", "1000000000"), null);
        ArgumentCaptor<Account> captor = ArgumentCaptor.forClass(Account.class);
        verify(accounts).saveAndFlush(captor.capture());
        assertThat(captor.getValue().toString()).doesNotContain("claveSegura1");
        assertThat(lastAudit().toString()).doesNotContain("claveSegura1");
    }

    @Test
    void aCleanupThatFailsLeavesAnAuditRecordNamingTheOrphanStep() {
        IdentityProvider flaky = org.mockito.Mockito.mock(IdentityProvider.class);
        when(flaky.createUser(anyString(), anyString())).thenReturn("uid-1");
        org.mockito.Mockito.doThrow(new ExternalServiceException("down")).when(flaky).deleteUser("uid-1");
        RegistrationServiceImpl s = new RegistrationServiceImpl(new RegistrationPolicy(CLOCK, "1.0"), accounts,
            roles, audit, flaky, clientProfiles, cleaner, emails, CLOCK, transactionManager);
        when(accounts.saveAndFlush(any(Account.class))).thenThrow(new IllegalArgumentException("boom"));

        assertThatThrownBy(() -> s.register(request("a@example.com", "anap", "1000000000"), "10.0.0.1"))
            .hasMessage("boom");

        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(audit, org.mockito.Mockito.atLeastOnce()).save(captor.capture());
        assertThat(captor.getAllValues()).extracting(AuditLog::getAction)
            .contains("REGISTER_COMPENSATION_FAILED:identity-user");
    }

    // ---- step 5: client profile and generalized compensation ----

    @Test
    void whenTheProfileCannotBeCreatedEverythingIsUndone() {
        clientProfiles.failNextCallWith(new ExternalServiceException("client-service is unavailable"));

        assertThatThrownBy(() -> service.register(request("a@example.com", "anap", "1000000000"), "10.0.0.1"))
            .isInstanceOf(ExternalServiceException.class);

        assertThat(identity.size()).isZero();
        assertThat(clientProfiles.size()).isZero();
        verify(accounts).deleteById(42L);
        assertThat(lastAudit().getResult()).isEqualTo("FAILURE");
        assertThat(lastAudit().getAction()).isEqualTo("REGISTER");
    }

    @Test
    void aRegistrationThatIsUndoneIsNeverAuditedAsSuccessful() {
        clientProfiles.failNextCallWith(new ExternalServiceException("down"));

        assertThatThrownBy(() -> service.register(request("a@example.com", "anap", "1000000000"), null))
            .isInstanceOf(ExternalServiceException.class);

        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(audit, org.mockito.Mockito.atLeastOnce()).save(captor.capture());
        assertThat(captor.getAllValues()).extracting(AuditLog::getResult).doesNotContain("SUCCESS");
    }

    @Test
    void aTimeoutStillDeletesTheProfileThatMayExistOnTheOtherSide() {
        ClientProfileGateway gateway = org.mockito.Mockito.mock(ClientProfileGateway.class);
        org.mockito.Mockito.doThrow(new ExternalServiceOutcomeUnknownException("timeout")).when(gateway)
            .createProfile(any());
        when(gateway.deleteProfile(42L)).thenReturn(ClientProfileGateway.DeleteResult.DELETED);
        RegistrationServiceImpl s = new RegistrationServiceImpl(new RegistrationPolicy(CLOCK, "1.0"), accounts,
            roles, audit, identity, gateway, cleanerOf(gateway), emails, CLOCK, transactionManager);

        assertThatThrownBy(() -> s.register(request("a@example.com", "anap", "1000000000"), null))
            .isInstanceOf(ExternalServiceException.class);

        verify(gateway).deleteProfile(42L);
        verify(accounts).deleteById(42L);
        assertThat(identity.size()).isZero();
    }

    @Test
    void aConflictFromClientServiceIsReportedAsAnUnavailableService() {
        ClientProfileGateway gateway = org.mockito.Mockito.mock(ClientProfileGateway.class);
        org.mockito.Mockito.doThrow(new ConflictException("The account already has a client profile"))
            .when(gateway).createProfile(any());
        RegistrationServiceImpl s = new RegistrationServiceImpl(new RegistrationPolicy(CLOCK, "1.0"), accounts,
            roles, audit, identity, gateway, cleanerOf(gateway), emails, CLOCK, transactionManager);

        assertThatThrownBy(() -> s.register(request("a@example.com", "anap", "1000000000"), null))
            .isInstanceOf(ExternalServiceException.class)
            .hasMessageNotContaining("already");
        verify(accounts).deleteById(42L);
        assertThat(identity.size()).isZero();
    }

    @Test
    void theProfileReceivesTheAccountIdNameAndPhone() {
        ClientProfileGateway gateway = org.mockito.Mockito.mock(ClientProfileGateway.class);
        RegistrationServiceImpl s = new RegistrationServiceImpl(new RegistrationPolicy(CLOCK, "1.0"), accounts,
            roles, audit, identity, gateway, cleanerOf(gateway), emails, CLOCK, transactionManager);

        s.register(request("a@example.com", "anap", "1000000000"), null);

        ArgumentCaptor<ClientProfileGateway.NewClientProfile> captor =
            ArgumentCaptor.forClass(ClientProfileGateway.NewClientProfile.class);
        verify(gateway).createProfile(captor.capture());
        assertThat(captor.getValue().accountId()).isEqualTo(42L);
        assertThat(captor.getValue().fullName()).isEqualTo("Ana Perez");
        assertThat(captor.getValue().phone()).isEqualTo("3000000000");
        verify(gateway, never()).deleteProfile(org.mockito.ArgumentMatchers.anyLong());
    }

    @Test
    void afterATimeoutANotFoundDeleteIsRetriedUntilTheLateProfileIsDeleted() {
        ClientProfileGateway gateway = org.mockito.Mockito.mock(ClientProfileGateway.class);
        org.mockito.Mockito.doThrow(new ExternalServiceOutcomeUnknownException("timeout")).when(gateway)
            .createProfile(any());
        when(gateway.deleteProfile(42L)).thenReturn(ClientProfileGateway.DeleteResult.NOT_FOUND,
            ClientProfileGateway.DeleteResult.DELETED);
        RegistrationServiceImpl s = new RegistrationServiceImpl(new RegistrationPolicy(CLOCK, "1.0"), accounts,
            roles, audit, identity, gateway, cleanerOf(gateway), emails, CLOCK, transactionManager);

        assertThatThrownBy(() -> s.register(request("a@example.com", "anap", "1000000000"), null))
            .isInstanceOf(ExternalServiceOutcomeUnknownException.class);

        verify(gateway, org.mockito.Mockito.times(2)).deleteProfile(42L);
        verify(queue, never()).enqueue(org.mockito.ArgumentMatchers.anyLong());
    }

    @Test
    void aNotFoundDeleteAfterAnAnsweredFailureIsFinalAndNothingIsRetried() {
        ClientProfileGateway gateway = org.mockito.Mockito.mock(ClientProfileGateway.class);
        org.mockito.Mockito.doThrow(new ExternalServiceException("refused")).when(gateway).createProfile(any());
        when(gateway.deleteProfile(42L)).thenReturn(ClientProfileGateway.DeleteResult.NOT_FOUND);
        RegistrationServiceImpl s = new RegistrationServiceImpl(new RegistrationPolicy(CLOCK, "1.0"), accounts,
            roles, audit, identity, gateway, cleanerOf(gateway), emails, CLOCK, transactionManager);

        assertThatThrownBy(() -> s.register(request("a@example.com", "anap", "1000000000"), null))
            .isInstanceOf(ExternalServiceException.class);

        verify(gateway).deleteProfile(42L);
        verify(queue, never()).enqueue(org.mockito.ArgumentMatchers.anyLong());
    }

    @Test
    void everyUndoIsTriedEvenWhenSomeFailAndEachOrphanIsAudited() {
        ClientProfileGateway gateway = org.mockito.Mockito.mock(ClientProfileGateway.class);
        org.mockito.Mockito.doThrow(new ExternalServiceException("down")).when(gateway).createProfile(any());
        org.mockito.Mockito.doThrow(new ExternalServiceException("down")).when(gateway).deleteProfile(42L);
        org.mockito.Mockito.doThrow(new IllegalStateException("db down")).when(accounts).deleteById(42L);
        IdentityProvider flaky = org.mockito.Mockito.mock(IdentityProvider.class);
        when(flaky.createUser(anyString(), anyString())).thenReturn("uid-1");
        org.mockito.Mockito.doThrow(new ExternalServiceException("down")).when(flaky).deleteUser("uid-1");
        RegistrationServiceImpl s = new RegistrationServiceImpl(new RegistrationPolicy(CLOCK, "1.0"), accounts,
            roles, audit, flaky, gateway, cleanerOf(gateway), emails, CLOCK, transactionManager);

        assertThatThrownBy(() -> s.register(request("a@example.com", "anap", "1000000000"), null))
            .isInstanceOf(ExternalServiceException.class).hasMessage("down");

        verify(gateway).deleteProfile(42L);
        verify(accounts).deleteById(42L);
        verify(flaky).deleteUser("uid-1");
        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(audit, org.mockito.Mockito.atLeastOnce()).save(captor.capture());
        assertThat(captor.getAllValues()).extracting(AuditLog::getAction).contains(
            "REGISTER_COMPENSATION_FAILED:client-profile",
            "REGISTER_COMPENSATION_FAILED:account",
            "REGISTER_COMPENSATION_FAILED:identity-user");
        assertThat(captor.getAllValues()).filteredOn(a -> a.getAction().startsWith("REGISTER_COMPENSATION"))
            .allMatch(a -> a.getUserId() == null || a.getUserId() == 42L);
    }

    @Test
    void ifTheSuccessAuditCannotBeWrittenTheRegistrationIsUndone() {
        when(audit.save(any(AuditLog.class))).thenThrow(new IllegalStateException("audit down"));

        assertThatThrownBy(() -> service.register(request("a@example.com", "anap", "1000000000"), null))
            .isInstanceOf(IllegalStateException.class);

        assertThat(clientProfiles.size()).isZero();
        assertThat(identity.size()).isZero();
        verify(accounts).deleteById(42L);
    }

    // ---- step 6: verification email ----

    @Test
    void ifTheEmailCannotBeRequestedEverythingIsUndone() {
        emails.failNextCallWith(new ExternalServiceException("notification-service is unavailable"));

        assertThatThrownBy(() -> service.register(request("a@example.com", "anap", "1000000000"), null))
            .isInstanceOf(ExternalServiceException.class);

        assertThat(emails.sent()).isEmpty();
        assertThat(clientProfiles.size()).isZero();
        assertThat(identity.size()).isZero();
        verify(accounts).deleteById(42L);
        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(audit, org.mockito.Mockito.atLeastOnce()).save(captor.capture());
        assertThat(captor.getAllValues()).extracting(AuditLog::getResult).doesNotContain("SUCCESS");
    }

    @Test
    void ifTheVerificationLinkCannotBeGeneratedEverythingIsUndone() {
        IdentityProvider idp = org.mockito.Mockito.mock(IdentityProvider.class);
        when(idp.createUser(anyString(), anyString())).thenReturn("uid-1");
        when(idp.verificationLink(anyString())).thenThrow(new ExternalServiceException("firebase down"));
        RegistrationServiceImpl s = new RegistrationServiceImpl(new RegistrationPolicy(CLOCK, "1.0"), accounts,
            roles, audit, idp, clientProfiles, cleaner, emails, CLOCK, transactionManager);

        assertThatThrownBy(() -> s.register(request("a@example.com", "anap", "1000000000"), null))
            .isInstanceOf(ExternalServiceException.class);

        assertThat(emails.sent()).isEmpty();
        assertThat(clientProfiles.size()).isZero();
        verify(idp).deleteUser("uid-1");
        verify(accounts).deleteById(42L);
    }

    @Test
    void theLinkIsNeverPartOfTheEmailToString() {
        VerificationEmailSender.VerificationEmail email =
            new VerificationEmailSender.VerificationEmail("a@example.com", "https://x/secret-token");
        assertThat(email.toString()).doesNotContain("secret-token");
    }

    @Test
    void aFailureAfterTheEmailWasSentStillUndoesTheRest() {
        when(audit.save(any(AuditLog.class))).thenThrow(new IllegalStateException("audit down"));

        assertThatThrownBy(() -> service.register(request("a@example.com", "anap", "1000000000"), null))
            .isInstanceOf(IllegalStateException.class);

        assertThat(emails.sent()).hasSize(1); // cannot be taken back
        assertThat(clientProfiles.size()).isZero();
        assertThat(identity.size()).isZero();
    }

    @Test
    void theRegisteredUserGetsTheClientRoleInTheToken() {
        service.register(request("a@example.com", "anap", "1000000000"), null);

        assertThat(identity.assignedRoles()).containsExactly("CLIENT");
    }

    @Test
    void ifTheRoleCannotBeAssignedEverythingIsUndone() {
        IdentityProvider idp = org.mockito.Mockito.mock(IdentityProvider.class);
        when(idp.createUser(anyString(), anyString())).thenReturn("uid-1");
        org.mockito.Mockito.doThrow(new ExternalServiceException("firebase down")).when(idp)
            .assignRole("uid-1", "CLIENT");
        RegistrationServiceImpl s = new RegistrationServiceImpl(new RegistrationPolicy(CLOCK, "1.0"), accounts,
            roles, audit, idp, clientProfiles, cleaner, emails, CLOCK, transactionManager);

        assertThatThrownBy(() -> s.register(request("a@example.com", "anap", "1000000000"), null))
            .isInstanceOf(ExternalServiceException.class);

        verify(idp).deleteUser("uid-1");
        verify(accounts, org.mockito.Mockito.never()).saveAndFlush(any(Account.class));
        assertThat(emails.sent()).isEmpty();
        assertThat(clientProfiles.size()).isZero();
    }
}
