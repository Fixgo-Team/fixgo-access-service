package co.fixgo.access.client;

import java.util.Optional;

/**
 * Port: checks the access token (the ID token the identity provider issued at login) of a private request (IC-03,
 * RNF-16): signature, validity period and issuer. The role comes from the token itself (the {@code role} claim).
 * It does not check that the token was revoked (that arrives with the sessions, RF1.4) nor the state of the account
 * (RNF-15).
 */
public interface TokenVerifier {

    /**
     * @param token the bearer token, without the {@code Bearer } prefix
     * @return the verified token, or empty if it is malformed, forged, expired or from another project
     * @throws co.fixgo.access.exception.ExternalServiceException if the provider could not be reached to check it
     */
    Optional<VerifiedToken> verify(String token);

    /**
     * @param uid user id in the identity provider
     * @param role value of the {@code role} claim, or null if the token has none
     */
    record VerifiedToken(String uid, String role) {
    }
}
