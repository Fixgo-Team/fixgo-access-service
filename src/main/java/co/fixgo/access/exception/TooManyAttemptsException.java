package co.fixgo.access.exception;

/** The per-IP login limit was reached (RNF-18): HTTP 429. */
public class TooManyAttemptsException extends BusinessException {

    public TooManyAttemptsException() {
        super(ErrorCode.TOO_MANY_REQUESTS, "Too many attempts, try again later");
    }
}
