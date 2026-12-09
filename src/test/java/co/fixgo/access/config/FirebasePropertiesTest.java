package co.fixgo.access.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class FirebasePropertiesTest {

    @Test
    void requiresTheProjectId() {
        assertThatThrownBy(() -> new FirebaseProperties(null, null, null).requireProjectId())
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("FIREBASE_PROJECT_ID");
        assertThatThrownBy(() -> new FirebaseProperties(" ", null, null).requireProjectId())
            .isInstanceOf(IllegalStateException.class);
        assertThat(new FirebaseProperties("demo", null, null).requireProjectId()).isEqualTo("demo");
    }

    @Test
    void blankOptionalSettingsCountAsMissing() {
        FirebaseProperties none = new FirebaseProperties("demo", " ", null);
        assertThat(none.hasCredentialsFile()).isFalse();
        assertThat(none.hasVerificationContinueUrl()).isFalse();

        FirebaseProperties both = new FirebaseProperties("demo", "/run/secrets/sa.json", "https://app.example/back");
        assertThat(both.hasCredentialsFile()).isTrue();
        assertThat(both.hasVerificationContinueUrl()).isTrue();
    }

    @Test
    void toStringDoesNotShowThePathNorTheUrl() {
        String text = new FirebaseProperties("demo", "/run/secrets/sa.json", "https://app.example/back").toString();
        assertThat(text).contains("demo").doesNotContain("sa.json").doesNotContain("app.example");
    }
}
