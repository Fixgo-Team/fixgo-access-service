package co.fixgo.access.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class LanguageTest {

    @Test
    void convertsToAndFromDatabaseCode() {
        LanguageConverter c = new LanguageConverter();
        assertThat(c.convertToDatabaseColumn(Language.EN)).isEqualTo("en");
        assertThat(c.convertToEntityAttribute("es")).isEqualTo(Language.ES);
        assertThat(c.convertToDatabaseColumn(null)).isNull();
        assertThat(c.convertToEntityAttribute(null)).isNull();
    }

    @Test
    void rejectsUnknownCode() {
        assertThatThrownBy(() -> Language.fromCode("fr")).isInstanceOf(IllegalArgumentException.class);
    }
}
