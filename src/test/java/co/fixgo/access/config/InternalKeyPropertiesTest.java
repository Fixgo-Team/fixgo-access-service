package co.fixgo.access.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class InternalKeyPropertiesTest {

    @Test
    void requireKeyFailsFastWhenMissingOrBlank() {
        assertThatThrownBy(() -> new InternalKeyProperties(null).requireKey()).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new InternalKeyProperties(" ").requireKey()).isInstanceOf(IllegalStateException.class);
        assertThat(new InternalKeyProperties("k-123").requireKey()).isEqualTo("k-123");
    }

    @Test
    void matchesOnlyTheExactKey() {
        InternalKeyProperties p = new InternalKeyProperties("secret-key");
        assertThat(p.matches("secret-key")).isTrue();
        assertThat(p.matches("secret-kez")).isFalse();
        assertThat(p.matches("secret-key ")).isFalse();
        assertThat(p.matches("")).isFalse();
        assertThat(p.matches(null)).isFalse();
    }

    @Test
    void anUnsetKeyNeverMatchesAnything() {
        assertThat(new InternalKeyProperties(null).matches("")).isFalse();
        assertThat(new InternalKeyProperties("").matches("")).isFalse();
    }

    @Test
    void theKeyNeverAppearsInToString() {
        assertThat(new InternalKeyProperties("secret-key").toString()).doesNotContain("secret-key");
    }
}
