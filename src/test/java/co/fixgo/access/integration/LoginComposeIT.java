package co.fixgo.access.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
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
 * Login end to end (RF1.2, RNF-18, RNF-29): auth-service and client-service run for real in Docker Compose, each with
 * its own MySQL, and auth-service talks to the real Firebase adapters against the Firebase Authentication emulator.
 * Only notification-service is a fake. Run with {@code ./mvnw verify -Pintegration}; without Docker it is skipped.
 *
 * <p>The scenarios share one account and run in order. The emulator forgets its users when it restarts, so the one
 * that stops it is the last.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class LoginComposeIT {

    private static final int ACCESS_PORT = 18081;
    private static final int CLIENT_PORT = 18086;
    private static final int ACCESS_DB_PORT = 13306;
    private static final int CLIENT_DB_PORT = 13307;
    private static final int EMULATOR_PORT = 19099;
    private static final String EMULATOR = "localhost:" + EMULATOR_PORT;
    private static final String PROJECT = "demo-fixgo-it";
    private static final String DB_USER = "fixgo_it";
    private static final String PASSWORD = "claveSegura1";
    private static final String WRONG_PASSWORD = "otraClave99";
    private static final String ADMIN_EMAIL = "admin@example.com";

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    private static ComposeStack stack;
    private static String dbPassword;
    private static String email;
    private static long accountId;
    private static String adminPassword;

    @BeforeAll
    static void startStack() throws Exception {
        assumeTrue(ComposeStack.dockerAvailable(), "Docker is not available: integration test skipped");
        dbPassword = secret(18);
        adminPassword = "Aa1" + secret(12);
        Map<String, String> env = new HashMap<>();
        env.put("IT_DB_ROOT_PASSWORD", secret(18));
        env.put("IT_DB_USERNAME", DB_USER);
        env.put("IT_DB_PASSWORD", dbPassword);
        env.put("IT_DATA_ENCRYPTION_KEY", secret(32));
        env.put("IT_INTERNAL_API_KEY", secret(32));
        env.put("IT_ACCESS_PORT", String.valueOf(ACCESS_PORT));
        env.put("IT_CLIENT_PORT", String.valueOf(CLIENT_PORT));
        env.put("IT_ACCESS_DB_PORT", String.valueOf(ACCESS_DB_PORT));
        env.put("IT_CLIENT_DB_PORT", String.valueOf(CLIENT_DB_PORT));
        env.put("IT_FIREBASE_EMULATOR_PORT", String.valueOf(EMULATOR_PORT));
        env.put("IT_IDENTITY_MODE", "real");
        env.put("IT_FIREBASE_AUTH_EMULATOR_HOST", "firebase-emulator:9099");
        // Short, so the test can watch the lock end without waiting for the 30 s of production.
        env.put("IT_ACCOUNT_LOCK_SYNC_INTERVAL", "5s");
        // The initial administrator (RF1.3), seeded when auth-service starts.
        env.put("IT_ADMIN_SEED_EMAIL", ADMIN_EMAIL);
        env.put("IT_ADMIN_SEED_PASSWORD", adminPassword);
        env.put("IT_ADMIN_SEED_USERNAME", "admin");
        env.put("IT_ADMIN_SEED_DOCUMENT_TYPE", "CC");
        env.put("IT_ADMIN_SEED_DOCUMENT_NUMBER", "1000000001");
        env.put("IT_ADMIN_SEED_BIRTH_DATE", "1985-03-02");
        stack = new ComposeStack("fixgo-it-login", Path.of("docker-compose.integration.yml").toAbsolutePath(),
            Path.of("target", "integration-login-compose.log").toAbsolutePath(), env);
        stack.up(Map.of(), true, "firebase-emulator", "access-service");
        waitForHealth(ACCESS_PORT);
        waitForHealth(CLIENT_PORT);
        warmUp();
    }

    /**
     * The first calls to a cold JVM (class loading, first connection to Firebase) can take longer than the 2 s limit
     * between services (RNF-12) and would fail the first scenario for a reason that has nothing to do with it. One
     * throwaway registration and one throwaway login warm both paths; later checks do not depend on them.
     */
    private static void warmUp() throws Exception {
        String id = unique();
        for (int attempt = 0; attempt < 3; attempt++) {
            if (register("warm" + id + attempt + "@example.com", "w" + id + attempt, id + attempt)
                    .statusCode() == 201) {
                break;
            }
        }
        for (int attempt = 0; attempt < 3; attempt++) {
            if (login("warm" + id + "0@example.com", WRONG_PASSWORD).statusCode() != 503) {
                break;
            }
        }
    }

    @AfterAll
    static void stopStack() {
        if (stack == null) {
            return;
        }
        stack.saveLogs("access-service", Path.of("target", "integration-login-access-service.log").toAbsolutePath());
        stack.saveLogs("firebase-emulator", Path.of("target", "integration-login-emulator.log").toAbsolutePath());
        if (!Boolean.getBoolean("fixgo.it.keep")) {
            stack.down();
        }
    }

    // ---------------------------------------------------------------- scenarios

    @Test
    @Order(1)
    void withTheEmailNotVerifiedTheRightPasswordIsRefusedWith403() throws Exception {
        String id = unique();
        email = "login" + id + "@example.com";
        HttpResponse<String> registered = register(email, "u" + id, id);
        assertThat(registered.statusCode()).as(registered.body()).isEqualTo(201);
        accountId = JSON.readTree(registered.body()).path("id").asLong();

        HttpResponse<String> login = login(email, PASSWORD);

        assertThat(login.statusCode()).as(login.body()).isEqualTo(403);
        assertThat(login.body()).doesNotContain("accessToken");
        assertThat(accessString("SELECT status FROM accounts WHERE id = ?", accountId)).isEqualTo("PENDING_VERIFICATION");
    }

    @Test
    @Order(2)
    void afterVerifyingTheEmailTheLoginWorksTheAccountIsActivatedAndTheTokenCarriesTheRole() throws Exception {
        clearIpHits();
        verifyEmailInTheEmulator(email);

        HttpResponse<String> login = login(email, PASSWORD);

        assertThat(login.statusCode()).as(login.body()).isEqualTo(200);
        JsonNode body = JSON.readTree(login.body());
        assertThat(body.path("refreshToken").asString()).isNotBlank();
        assertThat(body.path("expiresInSeconds").asLong()).isPositive();
        String payload = payloadOf(body.path("accessToken").asString());
        assertThat(payload).contains("\"role\":\"CLIENT\"").doesNotContain("account_id");
        assertThat(accessString("SELECT status FROM accounts WHERE id = ?", accountId)).isEqualTo("ACTIVE");
    }

    @Test
    @Order(3)
    void fiveWrongPasswordsLockTheAccountAndFirebaseItselfRefusesADirectAttempt() throws Exception {
        clearIpHits();
        HttpResponse<String> firstWrong = login(email, WRONG_PASSWORD);
        assertThat(firstWrong.statusCode()).isEqualTo(401);
        for (int i = 2; i <= 5; i++) {
            assertThat(login(email, WRONG_PASSWORD).statusCode()).isEqualTo(401);
        }

        assertThat(accessString("SELECT locked_until IS NOT NULL FROM accounts WHERE id = ?", accountId)).isEqualTo("1");
        // The right password is now answered like a wrong one: the same 401, with no token.
        HttpResponse<String> locked = login(email, PASSWORD);
        assertThat(locked.statusCode()).isEqualTo(401);
        assertThat(locked.body()).doesNotContain("accessToken");
        assertThat(JSON.readTree(locked.body()).path("code")).isEqualTo(JSON.readTree(firstWrong.body()).path("code"));
        // RNF-18: going straight to Firebase does not get around the lock.
        awaitDirectSignIn(email, PASSWORD, 400, "USER_DISABLED");
    }

    @Test
    @Order(4)
    void theLockSurvivesARestartOfAuthService() throws Exception {
        clearIpHits();
        stack.stop("access-service");
        stack.start("access-service");
        waitForHealth(ACCESS_PORT);

        assertThat(login(email, PASSWORD).statusCode()).isEqualTo(401);
        assertThat(accessString("SELECT locked_until IS NOT NULL FROM accounts WHERE id = ?", accountId)).isEqualTo("1");
        assertThat(directSignIn(email, PASSWORD).body()).contains("USER_DISABLED");
    }

    @Test
    @Order(5)
    void whenTheLockIsOverFirebaseIsEnabledAgainAndTheLoginWorks() throws Exception {
        clearIpHits();
        // The lock lasts 15 minutes: move its end to the past instead of waiting.
        update("UPDATE accounts SET locked_until = UTC_TIMESTAMP(6) - INTERVAL 1 MINUTE WHERE id = ?", accountId);

        awaitDirectSignIn(email, PASSWORD, 200, "idToken");

        HttpResponse<String> login = login(email, PASSWORD);
        assertThat(login.statusCode()).as(login.body()).isEqualTo(200);
        assertThat(accessCount("SELECT COUNT(*) FROM audit_log WHERE action = 'ACCOUNT_UNLOCKED' AND user_id = ?",
            accountId)).isEqualTo(1);
        assertThat(accessString("SELECT locked_until IS NULL FROM accounts WHERE id = ?", accountId)).isEqualTo("1");
    }

    @Test
    @Order(6)
    void theInitialAdministratorCanLogInWithoutVerifyingAnythingAndWasSeededOnlyOnce() throws Exception {
        clearIpHits();

        HttpResponse<String> login = login(ADMIN_EMAIL, adminPassword);

        assertThat(login.statusCode()).as(login.body()).isEqualTo(200);
        JsonNode body = JSON.readTree(login.body());
        assertThat(payloadOf(body.path("accessToken").asString())).contains("\"role\":\"ADMIN\"");
        assertThat(accessString("SELECT status FROM accounts WHERE email = ?", ADMIN_EMAIL)).isEqualTo("ACTIVE");
        assertThat(accessString("SELECT r.name FROM accounts a JOIN roles r ON r.id = a.role_id WHERE a.email = ?",
            ADMIN_EMAIL)).isEqualTo("ADMIN");
        // The service restarted in scenario 4 with the same variables: it did not seed a second time.
        assertThat(accessCount("SELECT COUNT(*) FROM accounts WHERE email = ?", ADMIN_EMAIL)).isEqualTo(1);
        assertThat(accessCount("SELECT COUNT(*) FROM audit_log WHERE action = 'ADMIN_SEEDED'")).isEqualTo(1);
    }

    @Test
    @Order(7)
    void accessByRoleIsEnforcedWithRealTokensAndAnAdministratorCanCreateAnother() throws Exception {
        clearIpHits();
        String adminToken = tokenOf(ADMIN_EMAIL, adminPassword);
        String clientToken = tokenOf(email, PASSWORD);
        String id = unique();
        String newAdminEmail = "admin2" + id + "@example.com";
        String json = """
            {"email":"%s","username":"a%s","password":"%s","documentType":"CC","documentNumber":"2%s",
             "birthDate":"1980-06-15"}""".formatted(newAdminEmail, id, PASSWORD, id);

        assertThat(post("/admin/administrators", json, null).statusCode()).as("no token").isEqualTo(401);
        assertThat(post("/admin/administrators", json, "not-a-token").statusCode()).as("forged").isEqualTo(401);
        assertThat(post("/admin/administrators", json, clientToken).statusCode()).as("a client").isEqualTo(403);
        assertThat(accessCount("SELECT COUNT(*) FROM accounts WHERE email = ?", newAdminEmail)).isZero();
        // The refused attempt of the client is audited with its account.
        assertThat(accessCount("SELECT COUNT(*) FROM audit_log WHERE action = 'ADMIN_CREATE_DENIED' "
            + "AND result = 'FAILURE' AND user_id = ?", accountId)).isEqualTo(1);

        HttpResponse<String> created = post("/admin/administrators", json, adminToken);
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        assertThat(created.body()).doesNotContain(PASSWORD).doesNotContain("password");
        assertThat(accessString("SELECT status FROM accounts WHERE email = ?", newAdminEmail)).isEqualTo("ACTIVE");
        assertThat(accessCount("SELECT COUNT(*) FROM audit_log WHERE action = 'ADMIN_CREATED'")).isEqualTo(1);

        // The new administrator signs in without verifying anything, with the ADMIN role in its token.
        HttpResponse<String> login = login(newAdminEmail, PASSWORD);
        assertThat(login.statusCode()).as(login.body()).isEqualTo(200);
        assertThat(payloadOf(JSON.readTree(login.body()).path("accessToken").asString()))
            .contains("\"role\":\"ADMIN\"");
    }

    @Test
    @Order(8)
    void theEleventhAttemptFromTheSameIpInTheWindowIs429() throws Exception {
        clearIpHits();
        // An email that does not exist: it fills the IP counter without locking the account of the other scenarios.
        String stranger = "nobody" + unique() + "@example.com";
        int tooMany = -1;
        for (int i = 1; i <= 12 && tooMany < 0; i++) {
            int status = login(stranger, WRONG_PASSWORD).statusCode();
            if (status == 429) {
                tooMany = i;
            } else {
                assertThat(status).as("attempt " + i).isEqualTo(401);
            }
        }

        assertThat(tooMany).as("the attempt that was refused").isEqualTo(11);
    }

    @Test
    @Order(9)
    void whenFirebaseIsDownTheAnswerIs503QuicklyAndItDoesNotCountTowardsTheLock() throws Exception {
        clearIpHits();
        stack.stop("firebase-emulator");
        try {
            long start = System.nanoTime();
            HttpResponse<String> login = login(email, PASSWORD);
            long millis = Duration.ofNanos(System.nanoTime() - start).toMillis();

            assertThat(login.statusCode()).as(login.body()).isEqualTo(503);
            assertThat(login.body()).doesNotContain("accessToken");
            assertThat(millis).as("RNF-12: no more than a few seconds, took " + millis + " ms").isLessThan(5_000);
            assertThat(accessString("SELECT failed_attempts FROM accounts WHERE id = ?", accountId)).isEqualTo("0");
        } finally {
            stack.start("firebase-emulator");
        }
    }

    // ---------------------------------------------------------------- Firebase (emulator)

    /** Applies the verification code the emulator recorded for the account: what the user does with the email link. */
    private static void verifyEmailInTheEmulator(String address) throws Exception {
        HttpResponse<String> codes = send(HttpRequest.newBuilder(
            URI.create("http://" + EMULATOR + "/emulator/v1/projects/" + PROJECT + "/oobCodes")).GET());
        String oobCode = null;
        for (JsonNode code : JSON.readTree(codes.body()).path("oobCodes")) {
            if ("VERIFY_EMAIL".equals(code.path("requestType").asString())
                    && address.equals(code.path("email").asString())) {
                oobCode = code.path("oobCode").asString();
            }
        }
        assertThat(oobCode).as("a verification code for the account in the emulator").isNotBlank();
        HttpResponse<String> applied = send(HttpRequest.newBuilder(URI.create("http://" + EMULATOR
                + "/identitytoolkit.googleapis.com/v1/accounts:update?key=emulator-ignores-this-key"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"oobCode\":\"" + oobCode + "\"}")));
        assertThat(applied.statusCode()).as(applied.body()).isEqualTo(200);
    }

    private static String tokenOf(String address, String password) throws Exception {
        HttpResponse<String> login = login(address, password);
        assertThat(login.statusCode()).as(login.body()).isEqualTo(200);
        return JSON.readTree(login.body()).path("accessToken").asString();
    }

    private static HttpResponse<String> post(String path, String json, String bearer) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri(ACCESS_PORT, path))
            .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json));
        if (bearer != null) {
            request.header("Authorization", "Bearer " + bearer);
        }
        return send(request);
    }

    /** The request a client would send straight to Firebase, without going through auth-service. */
    private static HttpResponse<String> directSignIn(String address, String password) throws Exception {
        String json = "{\"email\":\"" + address + "\",\"password\":\"" + password + "\",\"returnSecureToken\":true}";
        return send(HttpRequest.newBuilder(URI.create("http://" + EMULATOR
                + "/identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=emulator-ignores-this-key"))
            .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json)));
    }

    /** The disable and the enable are done by auth-service on its own schedule: wait for the expected answer. */
    private static void awaitDirectSignIn(String address, String password, int status, String bodyPart)
            throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
        HttpResponse<String> last = null;
        while (System.nanoTime() < deadline) {
            last = directSignIn(address, password);
            if (last.statusCode() == status && last.body().contains(bodyPart)) {
                return;
            }
            Thread.sleep(1000);
        }
        throw new AssertionError("Firebase never answered " + status + " with " + bodyPart + "; last status "
            + (last == null ? "none" : last.statusCode()));
    }

    // ---------------------------------------------------------------- helpers

    private static String payloadOf(String jwt) {
        return new String(Base64.getUrlDecoder().decode(jwt.split("\\.")[1]), StandardCharsets.UTF_8);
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

    private static HttpResponse<String> register(String address, String username, String document) throws Exception {
        String json = """
            {"fullName":"Ana Perez","phone":"3001234567","email":"%s","username":"%s","password":"%s",
             "documentType":"CC","documentNumber":"%s","birthDate":"1990-05-20",
             "acceptDataPolicy":true,"policyVersion":"1.0"}""".formatted(address, username, PASSWORD, document);
        return send(HttpRequest.newBuilder(uri(ACCESS_PORT, "/auth/register"))
            .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json)));
    }

    private static HttpResponse<String> login(String address, String password) throws Exception {
        String json = "{\"email\":\"" + address + "\",\"password\":\"" + password + "\",\"rememberMe\":false}";
        return send(HttpRequest.newBuilder(uri(ACCESS_PORT, "/auth/login"))
            .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json)));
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

    /** Each scenario starts with an empty per-IP counter, so the 10 attempts of the window do not run out. */
    private static void clearIpHits() throws SQLException {
        update("DELETE FROM login_ip_hits");
    }

    private static Connection connect() throws SQLException {
        return DriverManager.getConnection("jdbc:mysql://localhost:" + ACCESS_DB_PORT + "/fixgo_access"
            + "?useUnicode=true&characterEncoding=utf8&connectionTimeZone=UTC", DB_USER, dbPassword);
    }

    private static void update(String sql, Object... params) throws SQLException {
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            ps.executeUpdate();
        }
    }

    private static String accessString(String sql, Object... params) throws SQLException {
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    private static long accessCount(String sql, Object... params) throws SQLException {
        return Long.parseLong(accessString(sql, params));
    }
}
