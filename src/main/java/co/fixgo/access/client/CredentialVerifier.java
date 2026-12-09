package co.fixgo.access.client;

import java.util.Optional;

/**
 * Port to the identity provider for the login (RF1.2): checks email and password where they live. Separate from
 * {@link IdentityProvider}, which manages users during the registration.
 */
public interface CredentialVerifier {

    /**
     * @return the session, or empty if the provider rejects the credentials (wrong password, unknown email or
     *     disabled user)
     * @throws co.fixgo.access.exception.ExternalServiceException if the provider fails or times out
     */
    Optional<IdentitySession> verify(String email, String password);

    /** What the provider issues on a successful login. The tokens are credentials: never log them. */
    record IdentitySession(String uid, String idToken, String refreshToken, long expiresInSeconds,
                           boolean emailVerified) {

        @Override
        public String toString() {
            return "IdentitySession[uid=" + uid + ", expiresInSeconds=" + expiresInSeconds + ", emailVerified="
                + emailVerified + ", tokens=***]";
        }
    }
}
