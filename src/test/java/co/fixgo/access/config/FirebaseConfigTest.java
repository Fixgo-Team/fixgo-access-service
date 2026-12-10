package co.fixgo.access.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.fixgo.access.client.CredentialVerifier;
import co.fixgo.access.client.IdentityProvider;
import co.fixgo.access.client.IdentityUserLock;
import co.fixgo.access.client.firebase.FirebaseCredentialVerifier;
import co.fixgo.access.client.firebase.FirebaseIdentityProvider;
import co.fixgo.access.client.firebase.FirebaseUserLock;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class FirebaseConfigTest {

    @EnableConfigurationProperties({FirebaseProperties.class, ExternalCallProperties.class})
    static class Props { }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withUserConfiguration(Props.class, FirebaseConfig.class, FirebaseIdentityProvider.class,
            FirebaseUserLock.class, co.fixgo.access.client.firebase.FirebaseTokenVerifier.class);

    /** A service-account file with a throwaway key generated here: nothing real, nothing committed. */
    private static Path serviceAccountFile(Path dir) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        String key = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.UTF_8))
            .encodeToString(generator.generateKeyPair().getPrivate().getEncoded());
        String pem = "-----BEGIN PRIVATE KEY-----\n" + key + "\n-----END PRIVATE KEY-----\n";
        String json = "{\"type\":\"service_account\",\"project_id\":\"demo-fixgo\",\"private_key_id\":\"k1\","
            + "\"private_key\":\"" + pem.replace("\n", "\\n") + "\","
            + "\"client_email\":\"test@demo-fixgo.iam.gserviceaccount.com\",\"client_id\":\"1\","
            + "\"token_uri\":\"https://oauth2.googleapis.com/token\"}";
        return Files.writeString(dir.resolve("test-sa.json"), json);
    }

    @Test
    void realModeBuildsTheAdapterWithTheConfiguredTimeouts(@TempDir Path dir) throws Exception {
        Path file = serviceAccountFile(dir);
        runner.withPropertyValues("fixgo.integrations.identity=real", "fixgo.firebase.project-id=demo-fixgo",
            "fixgo.firebase.web-api-key=test-key",
            "fixgo.firebase.credentials-file=" + file, "fixgo.external.connect-timeout=1500ms",
            "fixgo.external.read-timeout=1800ms").run(ctx -> {
                assertThat(ctx).hasNotFailed();
                assertThat(ctx).hasSingleBean(FirebaseAuth.class);
                assertThat(ctx.getBean(IdentityProvider.class)).isInstanceOf(FirebaseIdentityProvider.class);
                assertThat(ctx.getBean(CredentialVerifier.class)).isInstanceOf(FirebaseCredentialVerifier.class);
                assertThat(ctx.getBean(IdentityUserLock.class)).isInstanceOf(FirebaseUserLock.class);
                assertThat(ctx.getBean(co.fixgo.access.client.TokenVerifier.class))
                    .isInstanceOf(co.fixgo.access.client.firebase.FirebaseTokenVerifier.class);
                FirebaseApp app = ctx.getBean(FirebaseApp.class);
                assertThat(app.getName()).isEqualTo(FirebaseConfig.APP_NAME);
                assertThat(app.getOptions().getProjectId()).isEqualTo("demo-fixgo");
                assertThat(app.getOptions().getConnectTimeout()).isEqualTo(1500);
                assertThat(app.getOptions().getReadTimeout()).isEqualTo(1800);
            });
        // The app is deleted with the context: the name can be used again.
        assertThat(FirebaseApp.getApps()).noneMatch(app -> app.getName().equals(FirebaseConfig.APP_NAME));
    }

    @Test
    void realModeWithoutProjectFailsFast(@TempDir Path dir) throws Exception {
        Path file = serviceAccountFile(dir);
        runner.withPropertyValues("fixgo.integrations.identity=real", "fixgo.firebase.web-api-key=test-key",
            "fixgo.firebase.credentials-file=" + file)
            .run(ctx -> {
                assertThat(ctx).hasFailed();
                assertThat(ctx.getStartupFailure()).hasRootCauseMessage("FIREBASE_PROJECT_ID is not set");
            });
    }

    @Test
    void realModeWithoutTheWebApiKeyFailsFast(@TempDir Path dir) throws Exception {
        Path file = serviceAccountFile(dir);
        runner.withPropertyValues("fixgo.integrations.identity=real", "fixgo.firebase.project-id=demo-fixgo",
            "fixgo.firebase.credentials-file=" + file).run(ctx -> {
                assertThat(ctx).hasFailed();
                assertThat(ctx.getStartupFailure()).hasRootCauseMessage("FIREBASE_WEB_API_KEY is not set");
            });
    }

    @Test
    void fakeModeBuildsNothing() {
        runner.withPropertyValues("fixgo.integrations.mode=fake").run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx).doesNotHaveBean(FirebaseApp.class);
            assertThat(ctx).doesNotHaveBean(FirebaseAuth.class);
            assertThat(ctx).doesNotHaveBean(IdentityProvider.class);
            assertThat(ctx).doesNotHaveBean(CredentialVerifier.class);
            assertThat(ctx).doesNotHaveBean(IdentityUserLock.class);
            assertThat(ctx).doesNotHaveBean(co.fixgo.access.client.TokenVerifier.class);
        });
    }

    @Test
    void anUnreadableCredentialsFileIsReportedWithoutQuotingIt(@TempDir Path dir) throws IOException {
        Path broken = Files.writeString(dir.resolve("broken-sa.json"), "not json");
        FirebaseProperties missing = new FirebaseProperties("demo", dir.resolve("absent-sa.json").toString(), null, null, null);
        FirebaseProperties garbled = new FirebaseProperties("demo", broken.toString(), null, null, null);

        assertThatThrownBy(() -> FirebaseConfig.credentials(missing)).isInstanceOf(UncheckedIOException.class)
            .hasMessageContaining("FIREBASE_CREDENTIALS_FILE").hasMessageNotContaining("absent-sa");
        assertThatThrownBy(() -> FirebaseConfig.credentials(garbled)).isInstanceOf(UncheckedIOException.class)
            .hasMessageNotContaining("not json");
    }

    @Test
    void withTheEmulatorNoCredentialsFileOrAccountIsNeeded() {
        FirebaseProperties emulator = new FirebaseProperties("demo-fixgo", null, null, "any-key", "localhost:9099");

        assertThat(emulator.hasAuthEmulator()).isTrue();
        assertThat(FirebaseConfig.credentials(emulator)).isNotNull();
        // A configured file is ignored when the emulator is on: the emulator never validates credentials.
        FirebaseProperties withFile = new FirebaseProperties("demo-fixgo", "/absent.json", null, "k", "localhost:9099");
        assertThat(FirebaseConfig.credentials(withFile)).isNotNull();
        assertThat(new FirebaseProperties("p", null, null, null, " ").hasAuthEmulator()).isFalse();
        assertThat(new FirebaseProperties("p", null, null, null, null).hasAuthEmulator()).isFalse();
    }
}
