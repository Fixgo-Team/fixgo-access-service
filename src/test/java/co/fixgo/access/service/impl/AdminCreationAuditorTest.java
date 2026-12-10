package co.fixgo.access.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.fixgo.access.model.Account;
import co.fixgo.access.model.AuditLog;
import co.fixgo.access.repository.AccountRepository;
import co.fixgo.access.repository.AuditLogRepository;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

class AdminCreationAuditorTest {

    private AccountRepository accounts;
    private AuditLogRepository audit;
    private AdminCreationAuditor auditor;

    @BeforeEach
    void setUp() {
        accounts = mock(AccountRepository.class);
        audit = mock(AuditLogRepository.class);
        auditor = new AdminCreationAuditor(accounts, audit);
    }

    private AuditLog saved() {
        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(audit).save(captor.capture());
        return captor.getValue();
    }

    @Test
    void recordsWhoTriedWhyItFailedAndFromWhere() {
        Account caller = org.springframework.beans.BeanUtils.instantiateClass(Account.class);
        ReflectionTestUtils.setField(caller, "id", 9L);
        when(accounts.findByFirebaseUid("uid-9")).thenReturn(Optional.of(caller));

        auditor.failed(AdminCreationAuditor.Reason.CONFLICT, "uid-9", "203.0.113.5");

        AuditLog record = saved();
        assertThat(record.getUserId()).isEqualTo(9L);
        assertThat(record.getAction()).isEqualTo("ADMIN_CREATE_CONFLICT");
        assertThat(record.getModule()).isEqualTo("AUTH");
        assertThat(record.getResult()).isEqualTo("FAILURE");
        assertThat(record.getIp()).isEqualTo("203.0.113.5");
    }

    @Test
    void aCallerWithoutAccountOrWithoutIdentityIsRecordedWithoutAnAccountId() {
        when(accounts.findByFirebaseUid("ghost")).thenReturn(Optional.empty());

        auditor.failed(AdminCreationAuditor.Reason.DENIED, "ghost", null);
        assertThat(saved().getUserId()).isNull();
        assertThat(saved().getAction()).isEqualTo("ADMIN_CREATE_DENIED");
    }

    @Test
    void aNullUidIsNotLookedUp() {
        auditor.failed(AdminCreationAuditor.Reason.ERROR, null, "10.0.0.1");

        assertThat(saved().getUserId()).isNull();
        org.mockito.Mockito.verifyNoInteractions(accounts);
    }

    @Test
    void aFailureToAuditNeverReachesTheCaller() {
        when(audit.save(any(AuditLog.class))).thenThrow(new IllegalStateException("database down"));

        auditor.failed(AdminCreationAuditor.Reason.UNAVAILABLE, null, null);

        verify(audit).save(any(AuditLog.class));
    }

    @Test
    void everyReasonHasItsOwnAction() {
        for (AdminCreationAuditor.Reason reason : AdminCreationAuditor.Reason.values()) {
            AdminCreationAuditor fresh = new AdminCreationAuditor(accounts, audit = mock(AuditLogRepository.class));
            fresh.failed(reason, null, null);
            assertThat(saved().getAction()).isEqualTo("ADMIN_CREATE_" + reason.name());
        }
    }
}
