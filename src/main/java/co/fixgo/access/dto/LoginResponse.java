package co.fixgo.access.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** Successful login (RF1.2). Tokens are hidden from toString to keep them out of logs. */
public record LoginResponse(
    @Schema(accessMode = Schema.AccessMode.READ_ONLY, description = "JWT, valid for 1 hour") String accessToken,
    @Schema(accessMode = Schema.AccessMode.READ_ONLY) String refreshToken,
    @Schema(example = "3600") long expiresInSeconds,
    AccountResponse account
) {

    @Override
    public String toString() {
        return "LoginResponse[expiresInSeconds=" + expiresInSeconds + ", account=" + account + ", tokens=***]";
    }
}
