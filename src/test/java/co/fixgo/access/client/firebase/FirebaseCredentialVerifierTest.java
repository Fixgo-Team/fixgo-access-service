package co.fixgo.access.client.firebase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.fixgo.access.client.CredentialVerifier.IdentitySession;
import co.fixgo.access.config.ExternalCallProperties;
import co.fixgo.access.config.FirebaseConfig;
import co.fixgo.access.config.FirebaseProperties;
import co.fixgo.access.exception.ExternalServiceException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Runs the adapter against a local stub of the Identity Toolkit API: no network, no real key. */
class FirebaseCredentialVerifierTest {

    private static final String KEY = "test-web-api-key-123";
    private static final String PATH = "/identitytoolkit.googleapis.com/v1/accounts:signInWithPassword";

    private HttpServer server;
    private final AtomicReference<String> query = new AtomicReference<>();
    private final AtomicReference<String> body = new AtomicReference<>();
    private volatile int status = 200;
    private volatile String answer = "";
    private volatile long delayMillis = 0;
    private FirebaseCredentialVerifier verifier;

    @BeforeEach
    void startStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(PATH, this::handle);
        server.start();
        verifier = verifierWithReadTimeout(Duration.ofSeconds(2));
    }

    @AfterEach
    void stopStub() {
        server.stop(0);
    }

    private FirebaseCredentialVerifier verifierWithReadTimeout(Duration readTimeout) {
        FirebaseProperties properties = new FirebaseProperties("demo", null, null, KEY,
            "127.0.0.1:" + server.getAddress().getPort());
        ExternalCallProperties timeouts = new ExternalCallProperties(Duration.ofSeconds(2), readTimeout);
        return new FirebaseCredentialVerifier(FirebaseConfig.identityToolkitClient(properties, timeouts), KEY);
    }

    private void handle(HttpExchange exchange) throws IOException {
        query.set(exchange.getRequestURI().getRawQuery());
        body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        try {
            Thread.sleep(delayMillis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        byte[] bytes = answer.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        try {
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                exchange.getResponseBody().write(bytes);
            }
        } catch (IOException ignored) {
            // The client gave up (timeout test).
        } finally {
            exchange.close();
        }
    }

    private static String token(String claimsJson) {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        return encoder.encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8)) + "."
            + encoder.encodeToString(claimsJson.getBytes(StandardCharsets.UTF_8)) + ".sig";
    }

    private static String success(String claimsJson) {
        return "{\"kind\":\"identitytoolkit#VerifyPasswordResponse\",\"localId\":\"uid-1\",\"email\":\"ana@example.com\","
            + "\"idToken\":\"" + token(claimsJson) + "\",\"registered\":true,\"refreshToken\":\"refresh-1\","
            + "\"expiresIn\":\"3600\"}";
    }

    private static String error(String message) {
        return "{\"error\":{\"code\":400,\"message\":\"" + message + "\"}}";
    }

    @Test
    void aValidLoginReturnsTheSessionAndSendsTheKeyAndTheCredentials() {
        answer = success("{\"email_verified\":true}");

        Optional<IdentitySession> session = verifier.verify("ana@example.com", "secret-pass-1");

        assertThat(session).hasValueSatisfying(found -> {
            assertThat(found.uid()).isEqualTo("uid-1");
            assertThat(found.refreshToken()).isEqualTo("refresh-1");
            assertThat(found.expiresInSeconds()).isEqualTo(3600);
            assertThat(found.emailVerified()).isTrue();
            assertThat(found.idToken()).isNotBlank();
        });
        assertThat(query.get()).isEqualTo("key=" + KEY);
        assertThat(body.get()).contains("\"email\":\"ana@example.com\"").contains("\"password\":\"secret-pass-1\"")
            .contains("\"returnSecureToken\":true");
    }

    @Test
    void theEmailVerifiedClaimOfTheTokenDecidesTheFlag() {
        answer = success("{\"email_verified\":false}");
        assertThat(verifier.verify("ana@example.com", "p")).get().extracting(IdentitySession::emailVerified)
            .isEqualTo(false);

        answer = success("{\"sub\":\"uid-1\"}");
        assertThat(verifier.verify("ana@example.com", "p")).get().extracting(IdentitySession::emailVerified)
            .isEqualTo(false);
    }

    @Test
    void theProviderRejectingTheCredentialsGivesAnEmptyResult() {
        status = 400;
        for (String reason : new String[] {"INVALID_PASSWORD", "EMAIL_NOT_FOUND", "INVALID_LOGIN_CREDENTIALS",
            "USER_DISABLED", "INVALID_EMAIL", "INVALID_PASSWORD : the password is invalid"}) {
            answer = error(reason);
            assertThat(verifier.verify("ana@example.com", "wrong")).as(reason).isEmpty();
        }
    }

    @Test
    void aThrottlingOrConfigurationErrorIsNotAFailedLogin() {
        status = 400;
        for (String reason : new String[] {"TOO_MANY_ATTEMPTS_TRY_LATER", "API key not valid. Please pass a valid API key.",
            "OPERATION_NOT_ALLOWED"}) {
            answer = error(reason);
            assertThatThrownBy(() -> verifier.verify("ana@example.com", "p")).as(reason)
                .isInstanceOf(ExternalServiceException.class).hasMessage("Identity provider is unavailable");
        }
    }

    @Test
    void aServerErrorOrAnEmptyBodyIsAnUnavailableProvider() {
        status = 503;
        answer = "";
        assertThatThrownBy(() -> verifier.verify("ana@example.com", "p")).isInstanceOf(ExternalServiceException.class);

        status = 200;
        answer = "";
        assertThatThrownBy(() -> verifier.verify("ana@example.com", "p")).isInstanceOf(ExternalServiceException.class);
    }

    @Test
    void anIncompleteOrMalformedSuccessIsAnUnavailableProvider() {
        for (String broken : new String[] {
            "{\"localId\":\"uid-1\"}",
            "{\"localId\":\"u\",\"idToken\":\"not-a-jwt\",\"refreshToken\":\"r\",\"expiresIn\":\"3600\"}",
            "{\"localId\":\"u\",\"idToken\":\"" + token("{}") + "\",\"refreshToken\":\"r\",\"expiresIn\":\"soon\"}",
            "{\"localId\":\"u\",\"idToken\":\"a.@@@.c\",\"refreshToken\":\"r\",\"expiresIn\":\"3600\"}"}) {
            answer = broken;
            assertThatThrownBy(() -> verifier.verify("ana@example.com", "p")).as(broken)
                .isInstanceOf(ExternalServiceException.class);
        }
    }

    @Test
    void aSlowProviderFailsAfterTheReadTimeoutWithoutLeakingTheKey() {
        answer = success("{\"email_verified\":true}");
        delayMillis = 1500;
        FirebaseCredentialVerifier quick = verifierWithReadTimeout(Duration.ofMillis(300));

        long start = System.nanoTime();
        assertThatThrownBy(() -> quick.verify("ana@example.com", "p")).isInstanceOf(ExternalServiceException.class)
            .hasMessageNotContaining(KEY).satisfies(e -> assertThat(e).hasNoCause());
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(1400));
    }

    @Test
    void anUnreachableProviderIsAnUnavailableProvider() {
        server.stop(0);

        assertThatThrownBy(() -> verifier.verify("ana@example.com", "p")).isInstanceOf(ExternalServiceException.class)
            .hasMessageNotContaining(KEY);
    }

    @Test
    void theSessionHidesItsTokens() {
        answer = success("{\"email_verified\":true}");

        String text = verifier.verify("ana@example.com", "p").orElseThrow().toString();

        assertThat(text).contains("uid-1").contains("tokens=***").doesNotContain("refresh-1");
    }
}
