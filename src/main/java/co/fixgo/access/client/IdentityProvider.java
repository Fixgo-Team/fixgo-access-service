package co.fixgo.access.client;

/**
 * Port to the identity provider (Firebase Authentication), where credentials live. The real adapter
 * arrives with the authentication ADR; until then a fake is used.
 */
public interface IdentityProvider {

    /**
     * Creates an unverified user and returns its UID.
     *
     * @throws co.fixgo.access.exception.ConflictException if the email already exists in the provider
     * @throws co.fixgo.access.exception.ExternalServiceException if the provider fails or times out
     */
    String createUser(String email, String password);

    /**
     * Link the user follows to verify the email (RF1.1). It is a credential: never log it.
     *
     * @throws co.fixgo.access.exception.ExternalServiceException if the provider fails or times out
     */
    String verificationLink(String email);

    /**
     * Puts the role (CLIENT, PROVIDER or ADMIN) in the user's token as the {@code role} claim (RF1.3, RNF-16). The
     * claim reaches the ID tokens issued from then on. Idempotent.
     *
     * @throws IllegalArgumentException if the role is not one of the three
     * @throws co.fixgo.access.exception.ExternalServiceException if the provider fails or times out
     */
    void assignRole(String uid, String role);

    /**
     * Marks the user's email as verified without the user following the link. Only for accounts the platform itself
     * creates (the initial administrator); a client verifies through the link (RF1.1). Idempotent.
     *
     * @throws co.fixgo.access.exception.ExternalServiceException if the provider fails or times out
     */
    void markEmailVerified(String uid);

    /** Compensation: removes the user. Deleting an unknown UID is not an error. */
    void deleteUser(String uid);
}
