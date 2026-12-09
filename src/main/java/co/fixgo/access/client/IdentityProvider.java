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

    /** Compensation: removes the user. Deleting an unknown UID is not an error. */
    void deleteUser(String uid);
}
