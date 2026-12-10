package co.fixgo.access.dto;

import co.fixgo.access.model.DocumentType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/**
 * Another administrator created by an administrator (RF1.3). The administrator chooses the initial password and hands it
 * over by a safe channel; it is never returned. Text fields are stripped before validation, the password never.
 */
public record CreateAdministratorRequest(
    @Schema(example = "admin2@example.com") @NotBlank @Email @Size(max = 254) String email,
    @Schema(example = "admin2") @NotBlank @Size(min = 3, max = 50) String username,
    @Schema(description = "At least 8 characters, with a letter and a number", accessMode = Schema.AccessMode.WRITE_ONLY, example = "claveSegura1")
    @NotBlank @Size(min = 8, max = 128)
    @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d).+$", message = "must contain at least one letter and one number")
    String password,
    @NotNull DocumentType documentType,
    @Schema(example = "1075123456") @NotBlank @Size(max = 30) String documentNumber,
    @Schema(description = "Must be an adult (RN-10)", example = "1985-03-02") @NotNull @Past LocalDate birthDate
) {

    public CreateAdministratorRequest {
        email = strip(email);
        username = strip(username);
        documentNumber = strip(documentNumber);
    }

    private static String strip(String value) {
        return value == null ? null : value.strip();
    }

    @Override
    public String toString() {
        return "CreateAdministratorRequest[email=***, username=***, password=***]";
    }
}
