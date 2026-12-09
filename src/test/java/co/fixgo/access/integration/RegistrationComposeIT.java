package co.fixgo.access.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Registration end to end with auth-service and client-service running for real in Docker Compose, each with
 * its own MySQL, and Firebase and notification-service in fake mode. Run with {@code ./mvnw verify -Pintegration}.
 * Needs Docker; without it the test is skipped. Secrets are generated here and live only in this process.
 * Set -Dfixgo.it.keep=true to leave the stack up after the run.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class RegistrationComposeIT {

    private static final int ACCESS_PORT = 18081;
    private static final int CLIENT_PORT = 18086;
    private static final int CLIENT_NORMAL_PORT = 18087;
    private static final int ACCESS_DB_PORT = 13306;
    private static final int CLIENT_DB_PORT = 13307;
    private static final String DB_USER = "fixgo_it";
    private static final String PHONE = "3001234567";
    private static final String PASSWORD = "claveSegura1";

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    private static ComposeStack stack;
    private static String dbPassword;
    private static String internalKey;

    @BeforeAll
    static void startStack() throws Exception {
        assumeTrue(ComposeStack.dockerAvailable(), "Docker is not available: integration test skipped");
        dbPassword = secret(18);
        internalKey = secret(32);
        Map<String, String> env = new HashMap<>();
        env.put("IT_DB_ROOT_PASSWORD", secret(18));
        env.put("IT_DB_USERNAME", DB_USER);
        env.put("IT_DB_PASSWORD", dbPassword);
        env.put("IT_DATA_ENCRYPTION_KEY", secret(32));
        env.put("IT_INTERNAL_API_KEY", internalKey);
        env.put("IT_ACCESS_PORT", String.valueOf(ACCESS_PORT));
        env.put("IT_CLIENT_PORT", String.valueOf(CLIENT_PORT));
        env.put("IT_CLIENT_NORMAL_PORT", String.valueOf(CLIENT_NORMAL_PORT));
        env.put("IT_ACCESS_DB_PORT", String.valueOf(ACCESS_DB_PORT));
        env.put("IT_CLIENT_DB_PORT", String.valueOf(CLIENT_DB_PORT));
        stack = new ComposeStack(Path.of("docker-compose.integration.yml").toAbsolutePath(),
            Path.of("target", "integration-compose.log").toAbsolutePath(), env);
        stack.up(Map.of(), true);
        waitForHealth(ACCESS_PORT);
        waitForHealth(CLIENT_PORT);
        warmUp();
    }

    /**
     * The first request to a cold JVM can take longer than the 2 s limit between services (RNF-12) and would
     * make the first scenario fail for a reason that has nothing to do with it. One throwaway registration
     * through the whole chain warms both services (it is a normal registration; later checks are relative).
     */
    private static void warmUp() throws Exception {
        String id = unique();
        for (int attempt = 0; attempt < 3; attempt++) {
            if (register("warm" + id + attempt + "@example.com", "w" + id + attempt, id + attempt)
                    .statusCode() == 201) {
                return;
            }
        }
    }

    @AfterAll
    static void stopStack() {
        if (stack != null) {
            stack.saveLogs("access-service", Path.of("target", "integration-access-service.log").toAbsolutePath());
            stack.saveLogs("client-service", Path.of("target", "integration-client-service.log").toAbsolutePath());
        }
        if (stack != null && !Boolean.getBoolean("fixgo.it.keep")) {
            stack.down();
        }
    }

    // ---------------------------------------------------------------- scenarios

    @Test
    @Order(1)
    void happyPathCreatesTheAccountAndTheEncryptedProfileAndAuditsBoth() throws Exception {
        String id = unique();
        String email = "it" + id + "@example.com";
        int usersBefore = identityUsers();

        HttpResponse<String> response = register(email, "u" + id, id);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        JsonNode body = JSON.readTree(response.body());
        long accountId = body.path("id").asLong();
        assertThat(body.path("status").asString()).isEqualTo("PENDING_VERIFICATION");
        assertThat(response.body()).doesNotContain(PHONE).doesNotContain(PASSWORD);

        assertThat(accessString("SELECT status FROM accounts WHERE id = ?", accountId))
            .isEqualTo("PENDING_VERIFICATION");
        String storedPhone = clientString("SELECT phone FROM client_profiles WHERE account_id = ?", accountId);
        assertThat(storedPhone).isNotBlank().isNotEqualTo(PHONE).doesNotContain(PHONE);
        assertThat(clientString("SELECT full_name FROM client_profiles WHERE account_id = ?", accountId))
            .isEqualTo("Ana Perez");
        assertThat(accessCount("SELECT COUNT(*) FROM audit_log WHERE action = 'REGISTER' AND result = 'SUCCESS' AND user_id = ?",
            accountId)).isEqualTo(1);
        assertThat(clientCount("SELECT COUNT(*) FROM audit_log WHERE action = 'CLIENT_PROFILE_CREATE' AND result = 'SUCCESS' AND user_id = ?",
            accountId)).isEqualTo(1);
        assertThat(identityUsers()).isEqualTo(usersBefore + 1);
        assertThat(emailRecipients()).contains(email);
    }

    @Test
    @Order(2)
    void aDuplicateEmailIsA409AndCreatesNothingInClientService() throws Exception {
        String id = unique();
        String email = "it" + id + "@example.com";
        assertThat(register(email, "u" + id, id).statusCode()).isEqualTo(201);
        long profiles = clientCount("SELECT COUNT(*) FROM client_profiles");
        int users = identityUsers();

        HttpResponse<String> second = register(email.toUpperCase(), "x" + id, "9" + id);

        assertThat(second.statusCode()).isEqualTo(409);
        assertThat(JSON.readTree(second.body()).path("detail").asString()).isEqualTo("Email already registered");
        assertThat(clientCount("SELECT COUNT(*) FROM client_profiles")).isEqualTo(profiles);
        assertThat(identityUsers()).isEqualTo(users);
    }

    @Test
    @Order(3)
    void whenClientServiceIsDownTheAnswerIs503QuicklyAndNothingStaysBehind() throws Exception {
        String id = unique();
        String email = "it" + id + "@example.com";
        int users = identityUsers();
        long failuresBefore = accessCount("SELECT COUNT(*) FROM audit_log WHERE action = 'REGISTER' AND result = 'FAILURE'");
        stack.stop("client-service");
        try {
            long start = System.nanoTime();
            HttpResponse<String> response = register(email, "u" + id, id);
            Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

            assertThat(response.statusCode()).as(response.body()).isEqualTo(503);
            // create (<= 2 s) + one delete (<= 2 s): a failing delete is not retried in the request
            assertThat(elapsed).as("calls between services time out in 2 s (RNF-12)").isLessThan(Duration.ofSeconds(10));
            assertThat(accessCount("SELECT COUNT(*) FROM accounts WHERE email = ?", email)).isZero();
            assertThat(identityUsers()).isEqualTo(users);
            assertThat(accessCount("SELECT COUNT(*) FROM audit_log WHERE action = 'REGISTER' AND result = 'FAILURE'"))
                .isGreaterThan(failuresBefore);
        } finally {
            stack.start("client-service");
            waitForHealth(CLIENT_PORT);
            warmUp(); // a cold restart makes the next create slower than 2 s and would break later scenarios
        }
    }

    @Test
    @Order(4)
    void aWrongInternalKeyMakesClientServiceRefuseAndTheRegistrationIsUndone() throws Exception {
        String id = unique();
        String email = "it" + id + "@example.com";
        stack.up(Map.of("IT_ACCESS_INTERNAL_API_KEY", "not-the-key-" + secret(8)), false, "access-service");
        waitForHealth(ACCESS_PORT);
        int users = identityUsers(); // the fake is in memory: the baseline is taken after the restart
        try {
            HttpResponse<String> response = register(email, "u" + id, id);

            assertThat(response.statusCode()).as(response.body()).isEqualTo(503);
            assertThat(accessCount("SELECT COUNT(*) FROM accounts WHERE email = ?", email)).isZero();
            assertThat(identityUsers()).isEqualTo(users);
        } finally {
            stack.up(Map.of(), false, "access-service"); // back to the shared key
            waitForHealth(ACCESS_PORT);
        }
    }

    @Test
    @Order(5)
    void ifTheVerificationEmailFailsTheProfileIsDeletedThroughTheRealDelete() throws Exception {
        String id = unique();
        String email = "it" + id + "@example.com";
        int users = identityUsers();
        long profiles = clientCount("SELECT COUNT(*) FROM client_profiles");
        long createsBefore = clientCount("SELECT COUNT(*) FROM audit_log WHERE action = 'CLIENT_PROFILE_CREATE' AND result = 'SUCCESS'");
        long deletesBefore = clientCount("SELECT COUNT(*) FROM audit_log WHERE action = 'CLIENT_PROFILE_DELETE' AND result = 'SUCCESS'");
        assertThat(send(HttpRequest.newBuilder(uri(ACCESS_PORT, "/test-support/fail-next/notification"))
            .POST(HttpRequest.BodyPublishers.noBody())).statusCode()).isEqualTo(204);

        HttpResponse<String> response = register(email, "u" + id, id);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(503);
        assertThat(accessCount("SELECT COUNT(*) FROM accounts WHERE email = ?", email)).isZero();
        assertThat(identityUsers()).isEqualTo(users);
        assertThat(clientCount("SELECT COUNT(*) FROM client_profiles")).isEqualTo(profiles);
        assertThat(clientCount("SELECT COUNT(*) FROM audit_log WHERE action = 'CLIENT_PROFILE_CREATE' AND result = 'SUCCESS'"))
            .isEqualTo(createsBefore + 1);
        assertThat(clientCount("SELECT COUNT(*) FROM audit_log WHERE action = 'CLIENT_PROFILE_DELETE' AND result = 'SUCCESS'"))
            .isEqualTo(deletesBefore + 1);
        assertThat(emailRecipients()).doesNotContain(email);
    }

    @Test
    @Order(6)
    void theInternalApiOfClientServiceRejectsCallsWithoutTheKey() throws Exception {
        String body = "{\"accountId\":987654321,\"fullName\":\"X\",\"phone\":\"3000000000\"}";
        HttpResponse<String> none = send(HttpRequest.newBuilder(uri(CLIENT_PORT, "/internal/clients"))
            .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)));
        HttpResponse<String> wrong = send(HttpRequest.newBuilder(uri(CLIENT_PORT, "/internal/clients"))
            .header("Content-Type", "application/json").header("X-Internal-Key", "wrong")
            .POST(HttpRequest.BodyPublishers.ofString(body)));
        HttpResponse<String> delete = send(HttpRequest.newBuilder(uri(CLIENT_PORT, "/internal/clients/987654321")).DELETE());

        assertThat(none.statusCode()).isEqualTo(401);
        assertThat(wrong.statusCode()).isEqualTo(401);
        assertThat(delete.statusCode()).isEqualTo(401);
        assertThat(none.body()).doesNotContain(internalKey);
        assertThat(clientCount("SELECT COUNT(*) FROM client_profiles WHERE account_id = 987654321")).isZero();
    }

    /**
     * Regression of the orphan profile. client-service is slow to create the profile (3 s > the 2 s limit,
     * RNF-12). auth-service gives up at 2 s and compensates: the first DELETE answers 404 because the creation
     * has not committed yet. Since the creation outcome is unknown, that 404 is not trusted and the delete is
     * retried once, 2 s later; once the late creation has committed it deletes the profile. Before the fix a profile with no
     * account stayed behind.
     */
    @Test
    @Order(7)
    void aSlowCreationDoesNotLeaveAProfileWithoutAnAccount() throws Exception {
        String id = unique();
        String email = "it" + id + "@example.com";
        long profiles = clientCount("SELECT COUNT(*) FROM client_profiles");
        long createsBefore = clientCount("SELECT COUNT(*) FROM audit_log WHERE action = 'CLIENT_PROFILE_CREATE' AND result = 'SUCCESS'");
        int users = identityUsers();
        assertThat(send(HttpRequest.newBuilder(uri(CLIENT_PORT, "/test-support/delay-next-create/3000"))
            .POST(HttpRequest.BodyPublishers.noBody())).statusCode()).isEqualTo(204);

        HttpResponse<String> response = register(email, "u" + id, id);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(503);
        assertThat(accessCount("SELECT COUNT(*) FROM accounts WHERE email = ?", email)).isZero();
        assertThat(identityUsers()).isEqualTo(users);
        assertThat(clientCount("SELECT COUNT(*) FROM audit_log WHERE action = 'CLIENT_PROFILE_CREATE' AND result = 'SUCCESS'"))
            .as("the late creation did commit").isEqualTo(createsBefore + 1);
        long lateAccountId = lastCreatedProfileAccountId();
        assertThat(clientCount("SELECT COUNT(*) FROM client_profiles")).as("and was deleted afterwards").isEqualTo(profiles);
        assertThat(clientCount("SELECT COUNT(*) FROM client_profiles WHERE account_id = ?", lateAccountId)).isZero();
        assertThat(clientCount("SELECT COUNT(*) FROM audit_log WHERE action = 'CLIENT_PROFILE_DELETE' AND result = 'SUCCESS' AND user_id = ?",
            lateAccountId)).isOne();
        assertThat(accessCount("SELECT COUNT(*) FROM pending_profile_cleanups WHERE account_id = ?", lateAccountId))
            .as("settled inside the request: nothing left for the reconciliation").isZero();
    }

    /**
     * The safety net. The creation is so slow (12 s) that the delete and its retry (about 4 s) both see 404: the
     * account id is queued. The reconciliation (timings shortened in the compose file) keeps retrying, does not
     * trust the 404 inside the grace period, and deletes the profile once the late creation has committed.
     */
    @Test
    @Order(9)
    void theReconciliationDeletesAProfileThatTheRequestCouldNotSettle() throws Exception {
        String id = unique();
        String email = "it" + id + "@example.com";
        long profiles = clientCount("SELECT COUNT(*) FROM client_profiles");
        long createsBefore = clientCount("SELECT COUNT(*) FROM audit_log WHERE action = 'CLIENT_PROFILE_CREATE' AND result = 'SUCCESS'");
        assertThat(send(HttpRequest.newBuilder(uri(CLIENT_PORT, "/test-support/delay-next-create/12000"))
            .POST(HttpRequest.BodyPublishers.noBody())).statusCode()).isEqualTo(204);

        HttpResponse<String> response = register(email, "u" + id, id);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(503);
        assertThat(accessCount("SELECT COUNT(*) FROM accounts WHERE email = ?", email)).isZero();
        awaitClient("the late creation", Duration.ofSeconds(60), () -> clientCount(
            "SELECT COUNT(*) FROM audit_log WHERE action = 'CLIENT_PROFILE_CREATE' AND result = 'SUCCESS'") > createsBefore);
        long lateAccountId = lastCreatedProfileAccountId();
        assertThat(accessCount("SELECT COUNT(*) FROM pending_profile_cleanups WHERE account_id = ?", lateAccountId))
            .as("queued: the request could not settle it").isOne();
        assertThat(accessCount("SELECT COUNT(*) FROM audit_log WHERE action = 'REGISTER_COMPENSATION_FAILED:client-profile' AND user_id = ?",
            lateAccountId)).isOne();

        awaitClient("the reconciliation", Duration.ofSeconds(90), () -> "DONE".equals(accessString(
            "SELECT status FROM pending_profile_cleanups WHERE account_id = ?", lateAccountId)));
        assertThat(clientCount("SELECT COUNT(*) FROM client_profiles")).isEqualTo(profiles);
        assertThat(clientCount("SELECT COUNT(*) FROM audit_log WHERE action = 'CLIENT_PROFILE_DELETE' AND result = 'SUCCESS' AND user_id = ?",
            lateAccountId)).isOne();
    }

    /** Same image, no integration profile: /test-support is closed (the integration one answers 204 without credentials). */
    @Test
    @Order(8)
    void testSupportIsNotReachableInTheNormalImage() throws Exception {
        stack.up(Map.of(), false, "client-service-normal");
        try {
            waitForHealth(CLIENT_NORMAL_PORT);
            String path = "/test-support/delay-next-create/3500";

            HttpResponse<String> integration = send(HttpRequest.newBuilder(uri(CLIENT_PORT, path))
                .POST(HttpRequest.BodyPublishers.noBody()));
            HttpResponse<String> normal = send(HttpRequest.newBuilder(uri(CLIENT_NORMAL_PORT, path))
                .POST(HttpRequest.BodyPublishers.noBody()));
            HttpResponse<String> normalWithKey = send(HttpRequest.newBuilder(uri(CLIENT_NORMAL_PORT, path))
                .header("X-Internal-Key", internalKey).POST(HttpRequest.BodyPublishers.noBody()));

            assertThat(integration.statusCode()).as("control: the integration profile exposes it").isEqualTo(204);
            assertThat(normal.statusCode()).isEqualTo(401);
            assertThat(normalWithKey.statusCode()).as("not even the internal key opens it").isEqualTo(401);
            // Disarm the pause armed above on the integration instance so it cannot affect later runs.
            send(HttpRequest.newBuilder(uri(CLIENT_PORT, "/test-support/delay-next-create/0"))
                .POST(HttpRequest.BodyPublishers.noBody()));
        } finally {
            stack.stop("client-service-normal");
        }
    }

    // ---------------------------------------------------------------- helpers

    /** account_id of the profile created last (the audit keeps it even after the profile is deleted). */
    private static long lastCreatedProfileAccountId() throws SQLException {
        return clientCount(
            "SELECT user_id FROM audit_log WHERE action = 'CLIENT_PROFILE_CREATE' AND result = 'SUCCESS' ORDER BY id DESC LIMIT 1");
    }

    private interface Check {
        boolean ok() throws Exception;
    }

    private static void awaitClient(String what, Duration timeout, Check check) throws Exception {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            if (check.ok()) {
                return;
            }
            Thread.sleep(500);
        }
        throw new AssertionError("timed out waiting for " + what);
    }

    private static String unique() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private static String secret(int bytes) {
        byte[] raw = new byte[bytes];
        new SecureRandom().nextBytes(raw);
        return Base64.getEncoder().encodeToString(raw);
    }

    private static URI uri(int port, String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private static HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return HTTP.send(request.timeout(Duration.ofSeconds(30)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private static HttpResponse<String> register(String email, String username, String document) throws Exception {
        String json = """
            {"fullName":"Ana Perez","phone":"%s","email":"%s","username":"%s","password":"%s",
             "documentType":"CC","documentNumber":"%s","birthDate":"1990-05-20",
             "acceptDataPolicy":true,"policyVersion":"1.0"}""".formatted(PHONE, email, username, PASSWORD, document);
        return send(HttpRequest.newBuilder(uri(ACCESS_PORT, "/auth/register"))
            .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json)));
    }

    private static JsonNode state() throws Exception {
        return JSON.readTree(send(HttpRequest.newBuilder(uri(ACCESS_PORT, "/test-support/state")).GET()).body());
    }

    private static int identityUsers() throws Exception {
        return state().path("identityUsers").asInt();
    }

    private static List<String> emailRecipients() throws Exception {
        List<String> out = new java.util.ArrayList<>();
        state().path("emailRecipients").forEach(n -> out.add(n.asString()));
        return out;
    }

    private static void waitForHealth(int port) throws Exception {
        long deadline = System.nanoTime() + Duration.ofMinutes(4).toNanos();
        Exception last = null;
        while (System.nanoTime() < deadline) {
            try {
                if (send(HttpRequest.newBuilder(uri(port, "/actuator/health")).GET()).statusCode() == 200) {
                    return;
                }
            } catch (Exception e) {
                last = e;
            }
            Thread.sleep(2000);
        }
        throw new IllegalStateException("service on port " + port + " did not become healthy", last);
    }

    private static Connection connect(int port, String database) throws SQLException {
        return DriverManager.getConnection("jdbc:mysql://localhost:" + port + "/" + database
            + "?useUnicode=true&characterEncoding=utf8&connectionTimeZone=UTC", DB_USER, dbPassword);
    }

    private static String query(int port, String database, String sql, Object... params) throws SQLException {
        try (Connection c = connect(port, database); PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    private static String accessString(String sql, Object... p) throws SQLException {
        return query(ACCESS_DB_PORT, "fixgo_access", sql, p);
    }

    private static String clientString(String sql, Object... p) throws SQLException {
        return query(CLIENT_DB_PORT, "fixgo_client", sql, p);
    }

    private static long accessCount(String sql, Object... p) throws SQLException {
        return Long.parseLong(accessString(sql, p));
    }

    private static long clientCount(String sql, Object... p) throws SQLException {
        return Long.parseLong(clientString(sql, p));
    }
}
