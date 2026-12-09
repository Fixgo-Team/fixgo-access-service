package co.fixgo.access.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ImmutableRecordsTest {

    @Test
    void loginAttemptKeepsValuesAndStampsCreationTime() {
        LoginAttempt la = new LoginAttempt(1L, "a@x.co", "10.0.0.1", "agent", false, false);
        la.onCreate();
        assertThat(la.getIp()).isEqualTo("10.0.0.1");
        assertThat(la.isSuccess()).isFalse();
        assertThat(la.getCreatedAt()).isNotNull();
    }

    @Test
    void auditLogKeepsValuesAndStampsCreationTime() {
        AuditLog log = new AuditLog(1L, "LOGIN", "auth", "OK", "10.0.0.1");
        log.onCreate();
        assertThat(log.getAction()).isEqualTo("LOGIN");
        assertThat(log.getCreatedAt()).isNotNull();
    }
}
