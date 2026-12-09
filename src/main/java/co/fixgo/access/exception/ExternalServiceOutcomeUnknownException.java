package co.fixgo.access.exception;

/**
 * The other service did not answer (timeout, connection lost): what it did, if anything, is unknown. Not the
 * same as a refusal: the request may still be running there and take effect later.
 */
public class ExternalServiceOutcomeUnknownException extends ExternalServiceException {

    public ExternalServiceOutcomeUnknownException(String message) {
        super(message);
    }
}
