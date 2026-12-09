package co.fixgo.access.dto;

import co.fixgo.access.model.DocumentType;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/**
 * Client registration (RF1.1, RL-01). {@code fullName} and {@code phone} are forwarded to
 * client-service and are not stored here. Adulthood (RN-10) is checked by the service.
 */
public record RegisterRequest(
    @NotBlank @Size(max = 150) String fullName,
    @NotBlank @Size(max = 20) String phone,
    @NotBlank @Email @Size(max = 254) String email,
    @NotBlank @Size(min = 3, max = 50) String username,
    @NotBlank @Size(min = 8, max = 128)
    @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d).+$", message = "must contain at least one letter and one number")
    String password,
    @NotNull DocumentType documentType,
    @NotBlank @Size(max = 30) String documentNumber,
    @NotNull @Past LocalDate birthDate,
    @AssertTrue(message = "the data processing policy must be accepted") boolean acceptDataPolicy,
    @NotBlank @Size(max = 20) String policyVersion
) {

    @Override
    public String toString() {
        return "RegisterRequest[email=" + email + ", username=" + username + ", password=***]";
    }
}
