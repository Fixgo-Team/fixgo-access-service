package co.fixgo.access.policy;

import co.fixgo.access.dto.RegisterRequest;
import co.fixgo.access.exception.BusinessRuleException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Business rules for registering a client: RN-10 (adults only) and RL-01 (explicit authorization to
 * process personal data, for the current policy version). Uniqueness (RN-11) is enforced by the service
 * and by the database. Tarjeta de identidad (RN-10) cannot be represented by {@code DocumentType}, so it
 * is rejected when the request is read.
 */
@Component
public class RegistrationPolicy {

    /** Legal age of majority in Colombia. */
    static final int MINIMUM_AGE_YEARS = 18;
    /** Age is a calendar-date concept: it is computed on the Colombian date, not the UTC one. */
    static final ZoneId BIRTHDAY_ZONE = ZoneId.of("America/Bogota");

    private final Clock clock;
    private final String currentPolicyVersion;

    public RegistrationPolicy(Clock clock, @Value("${fixgo.data-policy.version:1.0}") String currentPolicyVersion) {
        this.clock = clock;
        this.currentPolicyVersion = currentPolicyVersion;
    }

    public String currentPolicyVersion() {
        return currentPolicyVersion;
    }

    /** @throws BusinessRuleException if the registration breaks a rule */
    public void validate(RegisterRequest request) {
        if (!request.acceptDataPolicy()) {
            throw new BusinessRuleException("The data processing policy must be accepted");
        }
        if (!currentPolicyVersion.equals(request.policyVersion())) {
            throw new BusinessRuleException("The data processing policy version is not the current one");
        }
        if (!isAdult(request.birthDate())) {
            throw new BusinessRuleException("You must be of legal age to register");
        }
    }

    /** RN-10. Public so that the initial administrator is held to the same rule as a registration. */
    public boolean isAdult(LocalDate birthDate) {
        LocalDate today = LocalDate.now(clock.withZone(BIRTHDAY_ZONE));
        return !birthDate.isAfter(today) && Period.between(birthDate, today).getYears() >= MINIMUM_AGE_YEARS;
    }
}
