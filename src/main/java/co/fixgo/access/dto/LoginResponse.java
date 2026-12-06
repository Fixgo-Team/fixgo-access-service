package co.fixgo.access.dto;

/** Successful login (RF1.2). Tokens are hidden from toString to keep them out of logs. */
public record LoginResponse(
    String accessToken,
    String refreshToken,
    long expiresInSeconds,
    AccountResponse account
) {

    @Override
    public String toString() {
        return "LoginResponse[expiresInSeconds=" + expiresInSeconds + ", account=" + account + ", tokens=***]";
    }
}
