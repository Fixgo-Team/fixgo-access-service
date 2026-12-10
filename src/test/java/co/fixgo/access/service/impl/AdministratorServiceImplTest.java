package co.fixgo.access.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.fixgo.access.client.IdentityProvider;
import co.fixgo.access.dto.AdministratorResponse;
import co.fixgo.access.dto.CreateAdministratorRequest;
import co.fixgo.access.exception.BusinessRuleException;
import co.fixgo.access.exception.ConflictException;
import co.fixgo.access.exception.ExternalServiceException;
import co.fixgo.access.exception.FieldValidationException;
import co.fixgo.access.model.Account;
import co.fixgo.access.model.AccountStatus;
import co.fixgo.access.model.DocumentType;
import co.fixgo.access.model.Role;
import co.fixgo.access.policy.RegistrationPolicy;
import co.fixgo.access.repository.AccountRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

/** The creation of an administrator and what is audited when it fails, without HTTP or a database. */
class AdministratorServiceImplTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-09T15:00:00Z"), ZoneOffset.UTC);

    private AccountRepository accounts;
    private IdentityProvider identity;
    private AdministratorProvisioner provisioner;
    private AdminCreationAuditor auditor;
    private AdministratorServiceImpl service;

    @BeforeEach
    void setUp() {
        accounts = mock(AccountRepository.class);
        identity = mock(IdentityProvider.class);
        provisioner = mock(AdministratorProvisioner.class);
        auditor = mock(AdminCreationAuditor.class);
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new AdministratorServiceImpl(accounts, identity, provisioner,
            new RegistrationPolicy(CLOCK, "1.0"), auditor, tm);
        when(accounts.findByFirebaseUid("actor")).thenReturn(Optional.of(account(5L, "ADMIN", AccountStatus.ACTIVE)));
    }

    private static Account account(long id, String roleName, AccountStatus status) {
        Role role = org.springframework.beans.BeanUtils.instantiateClass(Role.class);
        ReflectionTestUtils.setField(role, "name", roleName);
        Account account = org.springframework.beans.BeanUtils.instantiateClass(Account.class);
        ReflectionTestUtils.setField(account, "id", id);
        ReflectionTestUtils.setField(account, "role", role);
        ReflectionTestUtils.setField(account, "status", status);
        ReflectionTestUtils.setField(account, "email", "new@example.com");
        ReflectionTestUtils.setField(account, "username", "newadmin");
        return account;
    }

    private static CreateAdministratorRequest request(String username, LocalDate birthDate) {
        return new CreateAdministratorRequest(" New@Example.com ", username, "claveSegura1", DocumentType.CC,
            "1000 000 001", birthDate);
    }

    private CreateAdministratorRequest valid() {
        return request("newadmin", LocalDate.of(1985, 3, 2));
    }

    private void assertAudited(AdminCreationAuditor.Reason reason) {
        verify(auditor).failed(eq(reason), eq("actor"), eq("10.0.0.1"));
    }

    @Test
    void createsTheAdministratorAndAuditsNothingAsAFailure() {
        when(identity.createUser("new@example.com", "claveSegura1")).thenReturn("uid-new");
        when(provisioner.complete(eq("uid-new"), any(), eq("ADMIN_CREATED"), eq(5L), eq("10.0.0.1")))
            .thenReturn(account(9L, "ADMIN", AccountStatus.ACTIVE));

        AdministratorResponse response = service.create(valid(), "actor", "10.0.0.1");

        assertThat(response.id()).isEqualTo(9L);
        assertThat(response.status()).isEqualTo(AccountStatus.ACTIVE);
        verify(auditor, never()).failed(any(), any(), any());
    }

    @Test
    void anInactiveOrNotAdministratorCallerIsDeniedAndAudited() {
        when(accounts.findByFirebaseUid("actor")).thenReturn(Optional.of(account(5L, "ADMIN", AccountStatus.SUSPENDED)));
        assertThatThrownBy(() -> service.create(valid(), "actor", "10.0.0.1")).isInstanceOf(AccessDeniedException.class);

        when(accounts.findByFirebaseUid("actor")).thenReturn(Optional.of(account(5L, "CLIENT", AccountStatus.ACTIVE)));
        assertThatThrownBy(() -> service.create(valid(), "actor", "10.0.0.1")).isInstanceOf(AccessDeniedException.class);

        when(accounts.findByFirebaseUid("actor")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.create(valid(), "actor", "10.0.0.1")).isInstanceOf(AccessDeniedException.class);

        verify(auditor, org.mockito.Mockito.times(3)).failed(AdminCreationAuditor.Reason.DENIED, "actor", "10.0.0.1");
        verify(identity, never()).createUser(any(), any());
    }

    @Test
    void aMinorIsAuditedAsNotAdultAndNothingIsCreated() {
        assertThatThrownBy(() -> service.create(request("newadmin", LocalDate.of(2020, 1, 1)), "actor", "10.0.0.1"))
            .isInstanceOf(BusinessRuleException.class);

        assertAudited(AdminCreationAuditor.Reason.NOT_ADULT);
        verify(identity, never()).createUser(any(), any());
    }

    @Test
    void anInvalidUsernameIsAuditedAsInvalid() {
        assertThatThrownBy(() -> service.create(request("ad min", LocalDate.of(1985, 3, 2)), "actor", "10.0.0.1"))
            .isInstanceOf(FieldValidationException.class);

        assertAudited(AdminCreationAuditor.Reason.INVALID);
    }

    @Test
    void aRepeatedEmailUsernameOrDocumentIsAuditedAsConflict() {
        when(accounts.existsByEmail("new@example.com")).thenReturn(true);
        assertThatThrownBy(() -> service.create(valid(), "actor", "10.0.0.1"))
            .isInstanceOf(ConflictException.class).hasMessage("Email already registered");

        when(accounts.existsByEmail("new@example.com")).thenReturn(false);
        when(accounts.existsByUsername("newadmin")).thenReturn(true);
        assertThatThrownBy(() -> service.create(valid(), "actor", "10.0.0.1"))
            .isInstanceOf(ConflictException.class).hasMessage("Username already taken");

        when(accounts.existsByUsername("newadmin")).thenReturn(false);
        when(accounts.existsByRole_NameAndDocumentTypeAndDocumentNumber("ADMIN", DocumentType.CC, "1000000001"))
            .thenReturn(true);
        assertThatThrownBy(() -> service.create(valid(), "actor", "10.0.0.1"))
            .isInstanceOf(ConflictException.class).hasMessage("Document already registered");

        verify(auditor, org.mockito.Mockito.times(3)).failed(AdminCreationAuditor.Reason.CONFLICT, "actor", "10.0.0.1");
        verify(identity, never()).createUser(any(), any());
    }

    @Test
    void aRaceOnTheUniqueConstraintIsAConflictToo() {
        when(identity.createUser(any(), any())).thenReturn("uid-new");
        when(provisioner.complete(any(), any(), any(), anyLong(), any()))
            .thenThrow(new DataIntegrityViolationException("uq_accounts_email"));

        assertThatThrownBy(() -> service.create(valid(), "actor", "10.0.0.1")).isInstanceOf(ConflictException.class)
            .hasMessage("Email already registered");

        assertAudited(AdminCreationAuditor.Reason.CONFLICT);
    }

    @Test
    void anIdentityProviderFailureIsAuditedAsUnavailable() {
        when(identity.createUser(any(), any())).thenThrow(new ExternalServiceException("down"));

        assertThatThrownBy(() -> service.create(valid(), "actor", "10.0.0.1"))
            .isInstanceOf(ExternalServiceException.class);

        assertAudited(AdminCreationAuditor.Reason.UNAVAILABLE);
    }

    @Test
    void anyOtherFailureIsAuditedAsErrorAndRethrownAsItIs() {
        when(identity.createUser(any(), any())).thenReturn("uid-new");
        IllegalStateException failure = new IllegalStateException("Role ADMIN is not seeded");
        when(provisioner.complete(any(), any(), any(), anyLong(), any())).thenThrow(failure);

        assertThatThrownBy(() -> service.create(valid(), "actor", "10.0.0.1")).isSameAs(failure);

        assertAudited(AdminCreationAuditor.Reason.ERROR);
    }
}
