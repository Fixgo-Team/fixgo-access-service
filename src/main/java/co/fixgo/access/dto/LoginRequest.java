package co.fixgo.access.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/** Login with email and password (RF1.2). */
public record LoginRequest(
    @NotBlank @Email String email,
    @NotBlank String password,
    boolean rememberMe
) {

    @Override
    public String toString() {
        return "LoginRequest[email=" + email + ", rememberMe=" + rememberMe + ", password=***]";
    }
}
