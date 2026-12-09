package co.fixgo.access.repository;

import static org.assertj.core.api.Assertions.assertThat;

import co.fixgo.access.model.Account;
import co.fixgo.access.model.AuditLog;
import co.fixgo.access.model.DocumentType;
import co.fixgo.access.model.Language;
import co.fixgo.access.model.LoginAttempt;
import co.fixgo.access.model.Role;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;

/** Runs against the real MySQL (docker compose up -d); every test rolls back. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class RepositoriesTest {

    @Autowired RoleRepository roles;
    @Autowired AccountRepository accounts;
    @Autowired LoginAttemptRepository attempts;
    @Autowired AuditLogRepository audit;

    private Account save(String tag, String roleName) {
        Role role = roles.findByName(roleName).orElseThrow();
        return accounts.saveAndFlush(Account.builder()
            .firebaseUid("uid-" + tag).email(tag + "@x.co").username("u" + tag)
            .documentType(DocumentType.CC).documentNumber("doc" + tag)
            .birthDate(LocalDate.of(1990, 1, 1)).role(role)
            .dataConsentAt(Instant.now()).dataPolicyVersion("1.0").build());
    }

    private static String tag() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    @Test
    void findsSeededRoles() {
        assertThat(roles.findByName("CLIENT")).isPresent();
        assertThat(roles.findByName("NOPE")).isEmpty();
    }

    @Test
    void savesAndFindsAccount() {
        String t = tag();
        Account saved = save(t, "CLIENT");

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(accounts.findByEmail(t + "@x.co")).isPresent();
        assertThat(accounts.findByFirebaseUid("uid-" + t)).isPresent();
        assertThat(accounts.existsByEmail(t + "@x.co")).isTrue();
        assertThat(accounts.existsByUsername("u" + t)).isTrue();
        assertThat(accounts.existsByEmail("none@x.co")).isFalse();
        assertThat(saved.getLanguage()).isEqualTo(Language.ES);
    }

    @Test
    void documentUniquenessIsPerRole() {
        String t = tag();
        save(t, "CLIENT");

        assertThat(accounts.existsByRole_NameAndDocumentTypeAndDocumentNumber("CLIENT", DocumentType.CC, "doc" + t)).isTrue();
        assertThat(accounts.existsByRole_NameAndDocumentTypeAndDocumentNumber("PROVIDER", DocumentType.CC, "doc" + t)).isFalse();
    }

    @Test
    void countsAttemptsByIpInsideTheWindow() {
        String ip = "10.9." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250);
        attempts.saveAndFlush(new LoginAttempt(null, "a@x.co", ip, "ua", false, false));
        attempts.saveAndFlush(new LoginAttempt(null, "b@x.co", ip, "ua", false, false));
        attempts.saveAndFlush(new LoginAttempt(null, "c@x.co", "10.8.8.8", "ua", false, false));

        Instant fiveMinutesAgo = Instant.now().minus(5, ChronoUnit.MINUTES);
        assertThat(attempts.countByIpAndCreatedAtAfter(ip, fiveMinutesAgo)).isEqualTo(2);
        assertThat(attempts.countByIpAndCreatedAtAfter(ip, Instant.now().plus(1, ChronoUnit.MINUTES))).isZero();
    }

    @Test
    void auditLogCanBeSavedAndQueried() {
        String action = "T4_" + tag();
        audit.save(new AuditLog(null, action, "auth", "OK", "127.0.0.1"));

        assertThat(audit.findByModuleAndAction("auth", action)).hasSize(1);
    }
}
