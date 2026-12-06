package co.fixgo.access.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.fixgo.access.dto.RegisterRequest;
import co.fixgo.access.exception.BusinessRuleException;
import co.fixgo.access.model.DocumentType;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class RegistrationPolicyTest {

    /** 2026-12-06 15:00 UTC = 10:00 in Colombia. */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-06T15:00:00Z"), ZoneOffset.UTC);
    private final RegistrationPolicy policy = new RegistrationPolicy(CLOCK, "1.0");

    private static RegisterRequest request(LocalDate birthDate, boolean accept, String version) {
        return new RegisterRequest("Ana Perez", "3000000000", "ana@example.com", "anap", "claveSegura1",
            DocumentType.CC, "1000000000", birthDate, accept, version);
    }

    @Test
    void acceptsAnAdultWithConsentToTheCurrentVersion() {
        assertThatCode(() -> policy.validate(request(LocalDate.of(1990, 5, 20), true, "1.0"))).doesNotThrowAnyException();
        assertThat(policy.currentPolicyVersion()).isEqualTo("1.0");
    }

    @Test
    void turningEighteenTodayIsAllowedButTomorrowIsNot() {
        assertThat(policy.isAdult(LocalDate.of(2008, 12, 6))).isTrue();
        assertThat(policy.isAdult(LocalDate.of(2008, 12, 7))).isFalse();
    }

    @Test
    void rejectsMinorsAndFutureBirthDates() {
        assertThatThrownBy(() -> policy.validate(request(LocalDate.of(2015, 1, 1), true, "1.0")))
            .isInstanceOf(BusinessRuleException.class).hasMessageContaining("legal age");
        assertThatThrownBy(() -> policy.validate(request(LocalDate.of(2030, 1, 1), true, "1.0")))
            .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void ageUsesTheColombianDateNotTheUtcOne() {
        // 2026-12-07 02:00 UTC is still 2026-12-06 21:00 in Colombia: someone born 2008-12-07 is not 18 yet.
        RegistrationPolicy lateNight = new RegistrationPolicy(
            Clock.fixed(Instant.parse("2026-12-07T02:00:00Z"), ZoneOffset.UTC), "1.0");
        assertThat(lateNight.isAdult(LocalDate.of(2008, 12, 7))).isFalse();
        assertThat(lateNight.isAdult(LocalDate.of(2008, 12, 6))).isTrue();
    }

    @Test
    void requiresConsentAndTheCurrentPolicyVersion() {
        assertThatThrownBy(() -> policy.validate(request(LocalDate.of(1990, 5, 20), false, "1.0")))
            .isInstanceOf(BusinessRuleException.class).hasMessageContaining("must be accepted");
        assertThatThrownBy(() -> policy.validate(request(LocalDate.of(1990, 5, 20), true, "0.9")))
            .isInstanceOf(BusinessRuleException.class).hasMessageContaining("version");
        assertThatThrownBy(() -> policy.validate(request(LocalDate.of(1990, 5, 20), true, null)))
            .isInstanceOf(BusinessRuleException.class);
    }
}
