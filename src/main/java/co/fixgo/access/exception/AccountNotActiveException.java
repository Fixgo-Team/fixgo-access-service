package co.fixgo.access.exception;

/** Right password, but the account cannot sign in: HTTP 403. Only whoever knows the password sees the reason. */
public class AccountNotActiveException extends BusinessException {

    public AccountNotActiveException(String message) {
        super(ErrorCode.FORBIDDEN, message);
    }
}
