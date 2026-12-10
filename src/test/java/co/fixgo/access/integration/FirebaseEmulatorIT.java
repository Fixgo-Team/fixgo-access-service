package co.fixgo.access.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import co.fixgo.access.client.CredentialVerifier;
import co.fixgo.access.client.CredentialVerifier.IdentitySession;
import co.fixgo.access.client.IdentityProvider;
import co.fixgo.access.client.IdentityUserLock;
import co.fixgo.access.client.firebase.FirebaseIdentityProvider;
import co.fixgo.access.client.firebase.FirebaseUserLock;
import co.fixgo.access.config.ExternalCallProperties;
import co.fixgo.access.config.FirebaseConfig;
import co.fixgo.access.config.FirebaseProperties;
import co.fixgo.access.exception.ConflictException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * The real Firebase adapters (F15-F17) against the Firebase Authentication emulator in Docker
 * ({@code ./mvnw verify -Pintegration}). Only the emulator starts: no MySQL and no other service. The emulator host is
 * given to the Admin SDK through the process environment by failsafe (pom.xml, profile integration).
 *
 * <p>It proves the adapters talk to the Firebase protocol, not that real Firebase behaves the same: the emulator is
 * Google's own, but limits such as OAuth, quotas and rate limiting are not reproduced.
 */
class FirebaseEmulatorIT {

    private static final int EMULATOR_PORT = 19099;
    private static final String HOST = "localhost:" + EMULATOR_PORT;
    private static final String PROJECT = "demo-fixgo-it";
    private static final String WEB_KEY = "emulator-ignores-this-key";

    private static ComposeStack stack;
    private static ConfigurableApplicationContext context;
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final SecureRandom RANDOM = new SecureRandom();

    private static IdentityProvider identity;
    private static CredentialVerifier verifier;
    private static IdentityUserLock lock;

    @EnableConfigurationProperties({FirebaseProperties.class, ExternalCallProperties.class})
    static class Props { }

    @BeforeAll
    static void startEmulator() throws Exception {
        assumeTrue(ComposeStack.dockerAvailable(), "Docker is not available: integration test skipped");
        assertThat(System.getenv("FIREBASE_AUTH_EMULATOR_HOST"))
            .as("failsafe must give the emulator host to the Admin SDK").isEqualTo(HOST);
        // Compose interpolates the whole file, so the variables of the other services need a value (never used here).
        Map<String, String> env = Map.of(
            "IT_FIREBASE_EMULATOR_PORT", String.valueOf(EMULATOR_PORT),
            "IT_DB_ROOT_PASSWORD", "unused", "IT_DB_USERNAME", "unused", "IT_DB_PASSWORD", "unused",
            "IT_DATA_ENCRYPTION_KEY", "unused", "IT_INTERNAL_API_KEY", "unused");
        stack = new ComposeStack("fixgo-it-firebase", Path.of("docker-compose.integration.yml").toAbsolutePath(),
            Path.of("target", "integration-firebase-compose.log").toAbsolutePath(), env);
        stack.up(Map.of(), true, "firebase-emulator");
        waitForEmulator();

        AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext();
        TestPropertyValues.of("fixgo.integrations.identity=real", "fixgo.firebase.project-id=" + PROJECT,
            "fixgo.firebase.web-api-key=" + WEB_KEY, "fixgo.firebase.auth-emulator-host=" + HOST)
            .applyTo(ctx);
        ctx.register(Props.class, FirebaseConfig.class, FirebaseIdentityProvider.class, FirebaseUserLock.class);
        ctx.refresh();
        context = ctx;
        identity = context.getBean(IdentityProvider.class);
        verifier = context.getBean(CredentialVerifier.class);
        lock = context.getBean(IdentityUserLock.class);
    }

    @AfterAll
    static void stopEmulator() {
        if (context != null) {
            context.close();
        }
        if (stack != null) {
            stack.saveLogs("firebase-emulator", Path.of("target", "integration-firebase-emulator.log").toAbsolutePath());
            stack.down();
        }
    }

    @Test
    void theAdaptersRegisterLogInAndDeleteAnAccountAgainstTheEmulator() {
        String email = uniqueEmail();
        String password = password();

        String uid = identity.createUser(email, password);
        assertThat(uid).isNotBlank();
        assertThat(identity.verificationLink(email)).contains("oobCode=");

        IdentitySession session = verifier.verify(email, password).orElseThrow();
        assertThat(session.uid()).isEqualTo(uid);
        assertThat(session.emailVerified()).isFalse();
        assertThat(session.idToken()).isNotBlank();
        assertThat(session.refreshToken()).isNotBlank();

        identity.deleteUser(uid);
        identity.deleteUser(uid); // an account that is already gone is not an error
        assertThat(verifier.verify(email, password)).isEmpty();
    }

    @Test
    void theRoleIsInTheTokenAsTheRoleClaimAndNothingElseIsAdded() {
        String email = uniqueEmail();
        String password = password();
        String uid = identity.createUser(email, password);
        try {
            identity.assignRole(uid, "CLIENT");

            String payload = payloadOf(verifier.verify(email, password).orElseThrow().idToken());
            assertThat(payload).contains("\"role\":\"CLIENT\"");
            assertThat(payload).doesNotContain("account_id");
        } finally {
            identity.deleteUser(uid);
        }
    }

    @Test
    void aWrongPasswordAndAnUnknownEmailAreTheSameAnswer() {
        String email = uniqueEmail();
        String uid = identity.createUser(email, password());
        try {
            assertThat(verifier.verify(email, "not-the-password-1A!")).isEmpty();
            assertThat(verifier.verify(uniqueEmail(), password())).isEmpty();
        } finally {
            identity.deleteUser(uid);
        }
    }

    @Test
    void aSecondAccountWithTheSameEmailIsAConflict() {
        String email = uniqueEmail();
        String uid = identity.createUser(email, password());
        try {
            assertThatThrownBy(() -> identity.createUser(email, password())).isInstanceOf(ConflictException.class);
        } finally {
            identity.deleteUser(uid);
        }
    }

    /** RNF-18: a locked account is also refused by Firebase itself, so the lock cannot be skipped by calling it directly. */
    @Test
    void aLockedAccountIsRefusedByFirebaseWhenCalledDirectlyAndWorksAgainWhenUnlocked() throws Exception {
        String email = uniqueEmail();
        String password = password();
        String uid = identity.createUser(email, password);
        try {
            lock.disableUser(uid);

            HttpResponse<String> direct = signInDirectly(email, password);
            assertThat(direct.statusCode()).isEqualTo(400);
            assertThat(direct.body()).contains("USER_DISABLED").doesNotContain("idToken");
            assertThat(verifier.verify(email, password)).isEmpty();

            lock.enableUser(uid);

            assertThat(signInDirectly(email, password).statusCode()).isEqualTo(200);
            assertThat(verifier.verify(email, password)).isPresent();
        } finally {
            identity.deleteUser(uid);
        }
    }

    @Test
    void lockingAnAccountThatDoesNotExistIsNotAnError() {
        lock.disableUser("no-such-uid-" + uniqueSuffix());
        lock.enableUser("no-such-uid-" + uniqueSuffix());
    }

    /** The same request a client would make straight to Firebase, with no help from the service. */
    private static HttpResponse<String> signInDirectly(String email, String password) throws Exception {
        String body = "{\"email\":\"" + email + "\",\"password\":\"" + password + "\",\"returnSecureToken\":true}";
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://" + HOST
                + "/identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=" + WEB_KEY))
            .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static void waitForEmulator() throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(90).toNanos();
        while (System.nanoTime() < deadline) {
            try {
                HttpRequest ping = HttpRequest.newBuilder(URI.create("http://" + HOST + "/")).build();
                if (HTTP.send(ping, HttpResponse.BodyHandlers.discarding()).statusCode() == 200) {
                    return;
                }
            } catch (java.io.IOException e) {
                // not up yet
            }
            Thread.sleep(1000);
        }
        throw new IllegalStateException("The Firebase emulator did not answer in 90 s. See target/integration-firebase-compose.log");
    }

    private static String payloadOf(String jwt) {
        return new String(Base64.getUrlDecoder().decode(jwt.split("\\.")[1]), StandardCharsets.UTF_8);
    }

    private static String uniqueSuffix() {
        byte[] bytes = new byte[8];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private static String uniqueEmail() {
        return "it-" + uniqueSuffix() + "@example.test";
    }

    private static String password() {
        return "Aa1!" + uniqueSuffix();
    }
}
