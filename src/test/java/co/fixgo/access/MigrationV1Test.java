package co.fixgo.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/** Verifies the V1 schema against the real MySQL (docker compose up -d). Test rows use unique values. */
@SpringBootTest
class MigrationV1Test {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void rolesAreSeeded() {
        List<String> roles = jdbc.queryForList("SELECT name FROM roles ORDER BY name", String.class);
        assertThat(roles).containsExactly("ADMIN", "CLIENT", "PROVIDER");
    }

    @Test
    void rejectsDuplicateEmailUsernameAndDocumentWithinRole() {
        String tag = tag();
        insertAccount(tag + "a", tag + "@x.co", "u" + tag, "CC", "doc" + tag, "CLIENT");

        assertThatThrownBy(() -> insertAccount(tag + "b", tag + "@x.co", "v" + tag, "CC", "d2" + tag, "CLIENT"))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertAccount(tag + "c", "o" + tag + "@x.co", "u" + tag, "CC", "d3" + tag, "CLIENT"))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertAccount(tag + "d", "p" + tag + "@x.co", "w" + tag, "CC", "doc" + tag, "CLIENT"))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void sameDocumentIsAllowedInAnotherRole() {
        String tag = tag();
        insertAccount(tag + "a", tag + "@x.co", "u" + tag, "CC", "doc" + tag, "CLIENT");
        insertAccount(tag + "b", "p" + tag + "@x.co", "p" + tag, "CC", "doc" + tag, "PROVIDER");
    }

    @Test
    void rejectsInvalidDocumentType() {
        String tag = tag();
        assertThatThrownBy(() -> insertAccount(tag, tag + "@x.co", "u" + tag, "TI", "doc" + tag, "CLIENT"))
            .isInstanceOf(DataAccessException.class);
    }

    @Test
    void auditLogAcceptsInsertsButRejectsUpdateAndDelete() {
        String action = "TEST_" + tag();
        jdbc.update("INSERT INTO audit_log (user_id, action, module, result, ip) VALUES (NULL, ?, 'auth', 'OK', '127.0.0.1')", action);

        assertThatThrownBy(() -> jdbc.update("UPDATE audit_log SET result = 'FAIL' WHERE action = ?", action))
            .hasMessageContaining("insert-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM audit_log WHERE action = ?", action))
            .hasMessageContaining("insert-only");
    }

    private void insertAccount(String uid, String email, String username, String docType, String doc, String role) {
        jdbc.update("""
            INSERT INTO accounts (firebase_uid, email, username, document_type, document_number, birth_date,
                                  role_id, data_consent_at, data_policy_version)
            VALUES (?, ?, ?, ?, ?, '1990-01-01', (SELECT id FROM roles WHERE name = ?), NOW(6), '1.0')
            """, uid, email, username, docType, doc, role);
    }

    private static String tag() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
