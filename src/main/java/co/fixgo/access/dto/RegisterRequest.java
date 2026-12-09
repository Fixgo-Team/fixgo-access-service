package co.fixgo.access.dto;

import io.swagger.v3.oas.annotations.media.Schema;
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
    @Schema(example = "Ana Pérez") @NotBlank @Size(max = 150) String fullName,
    @Schema(example = "3001234567") @NotBlank @Size(max = 20) String phone,
    @Schema(example = "ana@example.com") @NotBlank @Email @Size(max = 254) String email,
    @Schema(example = "anap") @NotBlank @Size(min = 3, max = 50) String username,
    @Schema(description = "At least 8 characters, with a letter and a number", accessMode = Schema.AccessMode.WRITE_ONLY, example = "claveSegura1")
    @NotBlank @Size(min = 8, max = 128)
    @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d).+$", message = "must contain at least one letter and one number")
    String password,
    @Schema(description = "Tarjeta de identidad is not accepted") @NotNull DocumentType documentType,
    @Schema(example = "1075123456") @NotBlank @Size(max = 30) String documentNumber,
    @Schema(description = "Must be an adult (RN-10)", example = "1990-05-20") @NotNull @Past LocalDate birthDate,
    @Schema(description = "Authorization to process personal data (RL-01); must be true") @AssertTrue(message = "the data processing policy must be accepted") boolean acceptDataPolicy,
    @Schema(example = "1.0") @NotBlank @Size(max = 20) String policyVersion
) {

    @Override
    public String toString() {
        return "RegisterRequest[email=" + email + ", username=" + username + ", password=***]";
    }
}
