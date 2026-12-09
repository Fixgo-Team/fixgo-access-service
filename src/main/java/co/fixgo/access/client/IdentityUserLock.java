package co.fixgo.access.client;

/**
 * Port to the identity provider to enforce the login lock where the credentials live (RF1.2, RNF-18). Both calls are
 * idempotent, and an unknown UID is not an error.
 */
public interface IdentityUserLock {

    /**
     * The provider rejects the logins of this user until it is enabled again.
     *
     * @throws co.fixgo.access.exception.ExternalServiceException if the provider fails or times out
     */
    void disableUser(String uid);

    /**
     * @throws co.fixgo.access.exception.ExternalServiceException if the provider fails or times out
     */
    void enableUser(String uid);
}
