package co.fixgo.access.exception;

public class ExternalServiceException extends BusinessException {

    public ExternalServiceException(String message) {
        super(ErrorCode.SERVICE_UNAVAILABLE, message);
    }
}
