package co.fixgo.access.dto;

import static org.assertj.core.api.Assertions.assertThat;

import co.fixgo.access.model.DocumentType;
import co.fixgo.access.model.Language;
import co.fixgo.access.model.Theme;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.time.LocalDate;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class DtoValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private RegisterRequest register(String email, String password, boolean accepted, LocalDate birth) {
        return new RegisterRequest("Ana Perez", "3001234567", email, "anap", password,
            DocumentType.CC, "123456", birth, accepted, "1.0");
    }

    private Set<String> invalidFields(Object dto) {
        return validator.validate(dto).stream()
            .map(v -> v.getPropertyPath().toString()).collect(Collectors.toSet());
    }

    @Test
    void validRegistrationHasNoViolations() {
        assertThat(validator.validate(register("a@x.co", "abcdef12", true, LocalDate.of(1990, 1, 1)))).isEmpty();
    }

    @Test
    void passwordNeedsEightCharsWithLetterAndNumber() {
        LocalDate b = LocalDate.of(1990, 1, 1);
        assertThat(invalidFields(register("a@x.co", "abc123", true, b))).containsExactly("password");
        assertThat(invalidFields(register("a@x.co", "abcdefgh", true, b))).containsExactly("password");
        assertThat(invalidFields(register("a@x.co", "12345678", true, b))).containsExactly("password");
    }

    @Test
    void rejectsBadEmailMissingConsentAndFutureBirthDate() {
        assertThat(invalidFields(register("not-an-email", "abcdef12", true, LocalDate.of(1990, 1, 1))))
            .containsExactly("email");
        assertThat(invalidFields(register("a@x.co", "abcdef12", false, LocalDate.of(1990, 1, 1))))
            .containsExactly("acceptDataPolicy");
        assertThat(invalidFields(register("a@x.co", "abcdef12", true, LocalDate.now().plusDays(1))))
            .containsExactly("birthDate");
    }

    @Test
    void loginRequestRequiresEmailAndPassword() {
        assertThat(validator.validate(new LoginRequest("a@x.co", "pw", true))).isEmpty();
        assertThat(invalidFields(new LoginRequest("", "", false))).contains("email", "password");
    }

    @Test
    void preferencesRequireBothValues() {
        assertThat(validator.validate(new UpdatePreferencesRequest(Language.EN, Theme.DARK))).isEmpty();
        assertThat(invalidFields(new UpdatePreferencesRequest(null, null))).containsExactlyInAnyOrder("language", "theme");
    }

    @Test
    void secretsNeverAppearInToString() {
        String reg = register("a@x.co", "abcdef12", true, LocalDate.of(1990, 1, 1)).toString();
        assertThat(reg).doesNotContain("abcdef12").contains("***");
        assertThat(new LoginRequest("a@x.co", "s3cretPw", false).toString()).doesNotContain("s3cretPw");
        String resp = new LoginResponse("ACCESS-TOKEN", "REFRESH-TOKEN", 3600, null).toString();
        assertThat(resp).doesNotContain("ACCESS-TOKEN").doesNotContain("REFRESH-TOKEN");
    }
}
