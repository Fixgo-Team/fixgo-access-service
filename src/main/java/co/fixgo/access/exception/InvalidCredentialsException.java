package co.fixgo.access.exception;

/**
 * Failed login: HTTP 401. One message for a wrong password, an unknown email and a locked account, so the answer
 * does not reveal which accounts exist or are locked.
 */
public class InvalidCredentialsException extends BusinessException {

    public InvalidCredentialsException() {
        super(ErrorCode.UNAUTHORIZED, "Invalid email or password");
    }
}
