package co.fixgo.access.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/** Login with email and password (RF1.2). */
public record LoginRequest(
    @Schema(example = "ana@example.com") @NotBlank @Email String email,
    @Schema(accessMode = Schema.AccessMode.WRITE_ONLY) @NotBlank String password,
    @Schema(description = "Keep the session (RF1.2)") boolean rememberMe
) {

    @Override
    public String toString() {
        return "LoginRequest[email=" + email + ", rememberMe=" + rememberMe + ", password=***]";
    }
}
