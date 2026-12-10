package co.fixgo.access.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.fixgo.access.client.fake.FakeIdentityProvider;
import co.fixgo.access.model.Account;
import co.fixgo.access.model.DocumentType;
import co.fixgo.access.repository.AccountRepository;
import co.fixgo.access.repository.RoleRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Access by role (RF1.3, RNF-16) through the real HTTP layer with the fake identity provider and the development
 * MySQL: every role, with and without a token, on the only private endpoint, and the creation of administrators.
 * Not transactional; each test uses its own accounts.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AdminControllerTest {

    private static final String PASSWORD = "claveMuySecreta9";
    private static final String URL = "/admin/administrators";

    @Autowired MockMvc mvc;
    @Autowired AccountRepository accounts;
    @Autowired RoleRepository roles;
    @Autowired FakeIdentityProvider identity;
    @Autowired JdbcTemplate jdbc;

    private final String ip = "198.19." + ThreadLocalRandom.current().nextInt(256) + "."
        + ThreadLocalRandom.current().nextInt(256);
    private final String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private final List<String> emails = new ArrayList<>();
    private Account actor;
    private String actorToken;

    @BeforeEach
    void createAnActiveAdministrator() {
        actor = account("actor", "ADMIN", true);
        actorToken = tokenOf(actor.getEmail());
    }

    @AfterEach
    void cleanUp() {
        for (String email : emails) {
            jdbc.query("select id, firebase_uid from accounts where email = ?", rs -> {
                jdbc.update("delete from login_attempts where account_id = ?", rs.getLong("id"));
                identity.deleteUser(rs.getString("firebase_uid"));
            }, email);
            jdbc.update("delete from accounts where email = ?", email);
            // A user created in the fake and not yet saved as an account.
            identity.verify(email, PASSWORD).ifPresent(session -> identity.deleteUser(session.uid()));
        }
        jdbc.update("delete from login_ip_hits where ip = ?", ip);
    }

    /** A saved account whose identity user has the given role in the token (or none). */
    private Account account(String name, String role, boolean active) {
        String email = name + "-" + tag + "@example.com";
        emails.add(email);
        String uid = identity.createUser(email, PASSWORD);
        identity.markEmailVerified(uid);
        if (role != null) {
            identity.assignRole(uid, role);
        }
        Account account = Account.builder()
            .firebaseUid(uid).email(email).username((name + tag).substring(0, Math.min(40, (name + tag).length())))
            .documentType(DocumentType.CC).documentNumber(name.hashCode() + tag)
            .birthDate(LocalDate.of(1985, 3, 2)).role(roles.findByName(role == null ? "CLIENT" : role).orElseThrow())
            .dataConsentAt(Instant.now()).dataPolicyVersion("1.0").build();
        if (active) {
            account.activate();
        }
        return accounts.save(account);
    }

    /** Failed attempts of this test (its IP is unique), by action, and who is recorded as the one who tried. */
    private List<Long> failures(String action) {
        return jdbc.query("select user_id from audit_log where action = ? and result = 'FAILURE' and ip = ?",
            (rs, i) -> rs.getObject("user_id") == null ? null : rs.getLong("user_id"), action, ip);
    }

    private String roleNameOf(Account account) {
        return jdbc.queryForObject("select r.name from accounts a join roles r on r.id = a.role_id where a.id = ?",
            String.class, account.getId());
    }

    private String tokenOf(String email) {
        return identity.verify(email, PASSWORD).orElseThrow().idToken();
    }

    private String body(String email, String username, String document, String birthDate, String password) {
        return """
            {"email":"%s","username":"%s","password":"%s","documentType":"CC","documentNumber":"%s","birthDate":"%s"}"""
            .formatted(email, username, password, document, birthDate);
    }

    private String newAdmin(String name) {
        String email = name + "-" + tag + "@example.com";
        emails.add(email);
        return body(email, name + tag, "9" + name.hashCode() + tag, "1990-01-01", PASSWORD);
    }

    private ResultActions create(String json, String authorization) throws Exception {
        var request = post(URL).contentType(MediaType.APPLICATION_JSON).content(json)
            .with(r -> {
                r.setRemoteAddr(ip);
                return r;
            });
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        return mvc.perform(request);
    }

    // ------------------------------------------------------------ who may call it

    @Test
    void withoutATokenTheAnswerIs401InTheStandardFormat() throws Exception {
        create(newAdmin("n1"), null).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void aForgedOrMalformedTokenIs401() throws Exception {
        create(newAdmin("n2"), "Bearer not-a-token").andExpect(status().isUnauthorized());
        create(newAdmin("n3"), "Basic dXNlcjpwYXNz").andExpect(status().isUnauthorized());
        create(newAdmin("n4"), "Bearer").andExpect(status().isUnauthorized());
    }

    @Test
    void aClientAndAProviderAreRefusedWith403() throws Exception {
        String client = tokenOf(account("client", "CLIENT", true).getEmail());
        String provider = tokenOf(account("provider", "PROVIDER", true).getEmail());

        create(newAdmin("n5"), "Bearer " + client).andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        create(newAdmin("n6"), "Bearer " + provider).andExpect(status().isForbidden());
        assertThat(accounts.existsByEmail("n5-" + tag + "@example.com")).isFalse();
        // The refused attempts are audited with who tried (the client and the provider accounts) and from where.
        assertThat(failures("ADMIN_CREATE_DENIED")).containsExactlyInAnyOrder(
            accounts.findByEmail("client-" + tag + "@example.com").orElseThrow().getId(),
            accounts.findByEmail("provider-" + tag + "@example.com").orElseThrow().getId());
    }

    @Test
    void aValidTokenWithoutARoleIsRefusedWith403() throws Exception {
        String noRole = tokenOf(account("norole", null, true).getEmail());

        create(newAdmin("n7"), "Bearer " + noRole).andExpect(status().isForbidden());

        assertThat(failures("ADMIN_CREATE_DENIED")).containsExactly(
            accounts.findByEmail("norole-" + tag + "@example.com").orElseThrow().getId());
    }

    @Test
    void anAdministratorWhoseAccountIsNotActiveIsRefusedEvenWithAValidToken() throws Exception {
        String suspended = tokenOf(account("susp", "ADMIN", false).getEmail());
        Account active = accounts.findByEmail("susp-" + tag + "@example.com").orElseThrow();
        active.suspend("test");
        accounts.save(active);

        create(newAdmin("n8"), "Bearer " + suspended).andExpect(status().isForbidden());

        assertThat(failures("ADMIN_CREATE_DENIED")).containsExactly(active.getId());
    }

    @Test
    void aTokenOfAnAdministratorWithoutAnAccountHereIsRefused() throws Exception {
        String email = "ghost-" + tag + "@example.com";
        emails.add(email);
        String uid = identity.createUser(email, PASSWORD);
        identity.assignRole(uid, "ADMIN");

        create(newAdmin("n9"), "Bearer " + tokenOf(email)).andExpect(status().isForbidden());

        // A caller without an account here is audited too, with no account id.
        assertThat(failures("ADMIN_CREATE_DENIED")).containsExactly((Long) null);
    }

    // ------------------------------------------------------------ creating an administrator

    @Test
    void anAdministratorCreatesAnotherOneWhoCanLogInAtOnceWithTheAdminRole() throws Exception {
        String json = newAdmin("ok1");

        create(json, "Bearer " + actorToken).andExpect(status().isCreated())
            .andExpect(jsonPath("$.email").value("ok1-" + tag + "@example.com"))
            .andExpect(jsonPath("$.status").value("ACTIVE"))
            .andExpect(jsonPath("$.password").doesNotExist());

        Account created = accounts.findByEmail("ok1-" + tag + "@example.com").orElseThrow();
        assertThat(roleNameOf(created)).isEqualTo("ADMIN");
        assertThat(identity.roleOf(created.getFirebaseUid())).isEqualTo("ADMIN");
        assertThat(jdbc.queryForObject("select user_id from audit_log where action = 'ADMIN_CREATED' "
            + "and user_id = ? order by id desc limit 1", Long.class, actor.getId())).isEqualTo(actor.getId());

        // It can sign in at once (the email is verified) and use its own token to create one more.
        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"ok1-" + tag + "@example.com\",\"password\":\"" + PASSWORD + "\"}")
                .with(r -> {
                    r.setRemoteAddr(ip);
                    return r;
                }))
            .andExpect(status().isOk()).andExpect(jsonPath("$.account.role").value("ADMIN"));
        create(newAdmin("ok2"), "Bearer " + tokenOf("ok1-" + tag + "@example.com")).andExpect(status().isCreated());
    }

    @Test
    void invalidFieldsAre400() throws Exception {
        create(body("not-an-email", "adm" + tag, "1" + tag, "1990-01-01", PASSWORD), "Bearer " + actorToken)
            .andExpect(status().isBadRequest());
        create(body("v1-" + tag + "@example.com", "adm" + tag, "1" + tag, "1990-01-01", "onlyletters"),
            "Bearer " + actorToken).andExpect(status().isBadRequest());
        create("{}", "Bearer " + actorToken).andExpect(status().isBadRequest());
        // A username that only fails after normalization reaches the service and is audited as invalid.
        create(body("v2-" + tag + "@example.com", "ad min", "1" + tag, "1990-01-01", PASSWORD),
            "Bearer " + actorToken).andExpect(status().isBadRequest());
        emails.add("v2-" + tag + "@example.com");

        assertThat(failures("ADMIN_CREATE_INVALID")).containsExactly(actor.getId());
    }

    @Test
    void aMinorIs422AndNothingIsLeftBehind() throws Exception {
        String email = "minor-" + tag + "@example.com";
        emails.add(email);

        create(body(email, "minor" + tag, "2" + tag, LocalDate.now().minusYears(10).toString(), PASSWORD),
            "Bearer " + actorToken).andExpect(status().isUnprocessableEntity());

        assertThat(accounts.existsByEmail(email)).isFalse();
        assertThat(identity.verify(email, PASSWORD)).isEmpty();
        assertThat(failures("ADMIN_CREATE_NOT_ADULT")).containsExactly(actor.getId());
    }

    @Test
    void aRepeatedEmailUsernameOrDocumentIs409() throws Exception {
        String first = newAdmin("dup1");
        create(first, "Bearer " + actorToken).andExpect(status().isCreated());

        create(first, "Bearer " + actorToken).andExpect(status().isConflict())
            .andExpect(jsonPath("$.detail").value("Email already registered"));
        create(body("dup2-" + tag + "@example.com", "dup1" + tag, "3" + tag, "1990-01-01", PASSWORD),
            "Bearer " + actorToken).andExpect(status().isConflict())
            .andExpect(jsonPath("$.detail").value("Username already taken"));
        emails.add("dup2-" + tag + "@example.com");
        create(body("dup3-" + tag + "@example.com", "dup3" + tag, "9" + "dup1".hashCode() + tag, "1990-01-01", PASSWORD),
            "Bearer " + actorToken).andExpect(status().isConflict())
            .andExpect(jsonPath("$.detail").value("Document already registered"));
        emails.add("dup3-" + tag + "@example.com");

        assertThat(failures("ADMIN_CREATE_CONFLICT")).containsExactly(actor.getId(), actor.getId(), actor.getId());
    }

    @Test
    void ifTheIdentityProviderFailsWhileCheckingTheTokenTheAnswerIs503AndNothingIsCreated() throws Exception {
        String json = newAdmin("down1");
        identity.failNextCallWith(new co.fixgo.access.exception.ExternalServiceException("down"));

        create(json, "Bearer " + actorToken).andExpect(status().isServiceUnavailable());

        assertThat(accounts.existsByEmail("down1-" + tag + "@example.com")).isFalse();
    }

    @Test
    void aSuccessfulCreationLeavesNoFailureRecordAndTheAuditNeverHoldsTheRequestData() throws Exception {
        create(newAdmin("clean1"), "Bearer " + actorToken).andExpect(status().isCreated());
        create(newAdmin("clean1"), "Bearer " + actorToken).andExpect(status().isConflict());

        assertThat(failures("ADMIN_CREATE_CONFLICT")).hasSize(1);
        assertThat(jdbc.queryForObject("select count(*) from audit_log where ip = ? and action like 'ADMIN_CREATE%' "
            + "and (action like ? or module like ? or result like ?)", Long.class, ip, "%" + tag + "%",
            "%" + PASSWORD + "%", "%" + PASSWORD + "%")).isZero();
    }

    // ------------------------------------------------------------ no public registration of administrators

    @Test
    void theRegistrationIgnoresARoleSentInTheRequestAndAlwaysCreatesAClient() throws Exception {
        String email = "reg-" + tag + "@example.com";
        emails.add(email);
        String json = """
            {"fullName":"Ana Perez","phone":"3001234567","email":"%s","username":"reg%s","password":"%s",
             "documentType":"CC","documentNumber":"7%s","birthDate":"1990-05-20","acceptDataPolicy":true,
             "policyVersion":"1.0","role":"ADMIN"}""".formatted(email, tag, PASSWORD, tag);

        mvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON).content(json)
                .with(r -> {
                    r.setRemoteAddr(ip);
                    return r;
                }))
            .andExpect(status().isCreated());

        Account created = accounts.findByEmail(email).orElseThrow();
        assertThat(roleNameOf(created)).isEqualTo("CLIENT");
        assertThat(identity.roleOf(created.getFirebaseUid())).isEqualTo("CLIENT");
    }
}
