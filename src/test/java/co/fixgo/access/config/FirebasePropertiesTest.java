package co.fixgo.access.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class FirebasePropertiesTest {

    @Test
    void requiresTheProjectId() {
        assertThatThrownBy(() -> new FirebaseProperties(null, null, null, null, null).requireProjectId())
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("FIREBASE_PROJECT_ID");
        assertThatThrownBy(() -> new FirebaseProperties(" ", null, null, null, null).requireProjectId())
            .isInstanceOf(IllegalStateException.class);
        assertThat(new FirebaseProperties("demo", null, null, null, null).requireProjectId()).isEqualTo("demo");
    }

    @Test
    void blankOptionalSettingsCountAsMissing() {
        FirebaseProperties none = new FirebaseProperties("demo", " ", null, null, null);
        assertThat(none.hasCredentialsFile()).isFalse();
        assertThat(none.hasVerificationContinueUrl()).isFalse();

        FirebaseProperties both = new FirebaseProperties("demo", "/run/secrets/sa.json", "https://app.example/back", null, null);
        assertThat(both.hasCredentialsFile()).isTrue();
        assertThat(both.hasVerificationContinueUrl()).isTrue();
    }

    @Test
    void toStringDoesNotShowThePathNorTheUrl() {
        String text = new FirebaseProperties("demo", "/run/secrets/sa.json", "https://app.example/back", null, null).toString();
        assertThat(text).contains("demo").doesNotContain("sa.json").doesNotContain("app.example");
    }

    @Test
    void requiresTheWebApiKeyAndHidesIt() {
        assertThatThrownBy(() -> new FirebaseProperties("demo", null, null, null, null).requireWebApiKey())
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("FIREBASE_WEB_API_KEY");
        assertThatThrownBy(() -> new FirebaseProperties("demo", null, null, " ", null).requireWebApiKey())
            .isInstanceOf(IllegalStateException.class);
        FirebaseProperties withKey = new FirebaseProperties("demo", null, null, "key-123", null);
        assertThat(withKey.requireWebApiKey()).isEqualTo("key-123");
        assertThat(withKey.toString()).doesNotContain("key-123");
    }

    @Test
    void theLoginEndpointIsTheEmulatorWhenOneIsConfigured() {
        assertThat(new FirebaseProperties("demo", null, null, "k", null).identityToolkitBaseUrl())
            .isEqualTo("https://identitytoolkit.googleapis.com");
        assertThat(new FirebaseProperties("demo", null, null, "k", " ").identityToolkitBaseUrl())
            .isEqualTo("https://identitytoolkit.googleapis.com");
        assertThat(new FirebaseProperties("demo", null, null, "k", "localhost:9099").identityToolkitBaseUrl())
            .isEqualTo("http://localhost:9099/identitytoolkit.googleapis.com");
    }
}
