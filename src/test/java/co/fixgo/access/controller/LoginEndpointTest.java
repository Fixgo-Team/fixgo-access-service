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
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * POST /auth/login through the real HTTP layer, with the fake identity provider and the development MySQL. Not
 * transactional: the per-IP limit must run outside any transaction. Each test uses its own account and IP.
 */
@SpringBootTest(properties = "logging.level.org.springframework.web=DEBUG")
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class LoginEndpointTest {

    private static final String PASSWORD = "claveMuySecreta9";

    @Autowired MockMvc mvc;
    @Autowired AccountRepository accounts;
    @Autowired RoleRepository roles;
    @Autowired FakeIdentityProvider identity;
    @Autowired JdbcTemplate jdbc;

    private final String ip = "198.18." + ThreadLocalRandom.current().nextInt(256) + "."
        + ThreadLocalRandom.current().nextInt(256);
    private String email;
    private String uid;
    private Long accountId;

    @BeforeEach
    void createAccount() {
        String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        email = "http-" + tag + "@example.com";
        uid = identity.createUser(email, PASSWORD);
        accountId = accounts.save(Account.builder()
            .firebaseUid(uid).email(email).username("h" + tag)
            .documentType(DocumentType.CC).documentNumber(tag)
            .birthDate(LocalDate.of(1990, 1, 1)).role(roles.findByName("CLIENT").orElseThrow())
            .dataConsentAt(Instant.now()).dataPolicyVersion("1.0").build()).getId();
    }

    @AfterEach
    void removeAccount() {
        jdbc.update("delete from login_attempts where account_id = ?", accountId);
        jdbc.update("delete from login_ip_hits where ip = ?", ip);
        jdbc.update("delete from accounts where id = ?", accountId);
        identity.deleteUser(uid);
    }

    private ResultActions send(String body) throws Exception {
        return mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content(body)
            .header("User-Agent", "FixGo-Test/1.0")
            .with(request -> {
                request.setRemoteAddr(ip);
                return request;
            }));
    }

    private ResultActions login(String password) throws Exception {
        return send("""
            {"email":"  %s ","password":"%s","rememberMe":false}""".formatted(email, password));
    }

    @Test
    void aVerifiedUserSignsInWithoutAnyTokenInTheRequest() throws Exception {
        identity.markEmailVerified(uid);

        login(PASSWORD)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accessToken").isNotEmpty())
            .andExpect(jsonPath("$.refreshToken").isNotEmpty())
            .andExpect(jsonPath("$.expiresInSeconds").value(3600))
            .andExpect(jsonPath("$.account.id").value(accountId))
            .andExpect(jsonPath("$.account.role").value("CLIENT"))
            .andExpect(jsonPath("$.account.status").value("ACTIVE"));

        assertThat(jdbc.queryForMap("select * from login_attempts where account_id = ?", accountId))
            .containsEntry("ip", ip).containsEntry("user_agent", "FixGo-Test/1.0");
    }

    @Test
    void anUnverifiedUserGets403AndNoTokens() throws Exception {
        login(PASSWORD)
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"))
            .andExpect(jsonPath("$.detail").value("Verify your email before signing in"))
            .andExpect(jsonPath("$.accessToken").doesNotExist());
    }

    /** RNF-18 verification: 11 attempts in a row from one IP. */
    @Test
    void theEleventhAttemptFromTheSameIpGets429() throws Exception {
        identity.markEmailVerified(uid);
        for (int i = 0; i < 10; i++) {
            login("claveErrada1").andExpect(status().isUnauthorized());
        }

        login(PASSWORD)
            .andExpect(status().isTooManyRequests())
            .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));

        assertThat(jdbc.queryForObject("select count(*) from login_attempts where account_id = ?", Long.class,
            accountId)).isEqualTo(11);
    }

    @Test
    void invalidFieldsGet400AndDoNotCountTowardsTheLimit() throws Exception {
        send("{\"email\":\"not-an-email\",\"password\":\"\"}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        assertThat(jdbc.queryForObject("select count(*) from login_ip_hits where ip = ?", Long.class, ip)).isZero();
    }

    @Test
    void neitherThePasswordNorTheTokensReachTheLogs(CapturedOutput output) throws Exception {
        login(PASSWORD).andExpect(status().isForbidden());
        identity.markEmailVerified(uid);
        login(PASSWORD).andExpect(status().isOk());
        send("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\",")
            .andExpect(status().isBadRequest());

        assertThat(output.getAll())
            .contains("LoginRequest[")
            .doesNotContain(PASSWORD, "fake-id-token", "fake-refresh-token");
    }
}
