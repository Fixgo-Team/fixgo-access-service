package co.fixgo.access.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/**
 * Login with email and password (RF1.2). The email is stripped before validation, like in the registration; the
 * password is taken as sent.
 */
public record LoginRequest(
    @Schema(example = "ana@example.com") @NotBlank @Email String email,
    @Schema(accessMode = Schema.AccessMode.WRITE_ONLY) @NotBlank String password,
    @Schema(description = "Keep the session (RF1.2); false if omitted") Boolean rememberMe
) {

    public LoginRequest {
        email = email == null ? null : email.strip();
        rememberMe = Boolean.TRUE.equals(rememberMe);
    }

    @Override
    public String toString() {
        return "LoginRequest[email=" + email + ", rememberMe=" + rememberMe + ", password=***]";
    }
}
