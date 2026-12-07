package co.fixgo.access.service;

import co.fixgo.access.client.CredentialVerifier.IdentitySession;
import co.fixgo.access.dto.LoginRequest;

/** Login with email and password: records every attempt and locks the account (RF1.2, RNF-18). */
public interface LoginService {

    /**
     * Call it outside any transaction: it waits for the identity provider.
     *
     * @throws co.fixgo.access.exception.InvalidCredentialsException if the credentials are rejected or the account
     *     is locked
     * @throws co.fixgo.access.exception.ExternalServiceException if the identity provider fails; it does not count
     *     towards the lock
     */
    AuthenticatedLogin authenticate(LoginRequest request, String ip, String userAgent);

    record AuthenticatedLogin(Long accountId, IdentitySession session) {
    }
}
