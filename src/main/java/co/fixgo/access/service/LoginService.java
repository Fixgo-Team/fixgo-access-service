package co.fixgo.access.service;

import co.fixgo.access.dto.LoginRequest;
import co.fixgo.access.dto.LoginResponse;

/**
 * Login with email and password: limits the attempts per IP, records each one, locks the account and admits only
 * active accounts (RF1.1, RF1.2, RNF-18).
 */
public interface LoginService {

    /**
     * Call it outside any transaction: it waits for the identity provider. The first successful login after the
     * email is verified activates the account.
     *
     * @throws co.fixgo.access.exception.TooManyAttemptsException if the IP is over its limit
     * @throws co.fixgo.access.exception.InvalidCredentialsException if the credentials are rejected or the account
     *     is locked
     * @throws co.fixgo.access.exception.AccountNotActiveException if the password is right but the account is not
     *     verified, is suspended or is deactivated
     * @throws co.fixgo.access.exception.ExternalServiceException if the identity provider fails; it does not count
     *     towards the lock
     */
    LoginResponse login(LoginRequest request, String ip, String userAgent);
}
