package co.fixgo.access.exception;

/** A single field breaks a validation rule that bean validation cannot express. HTTP 400 with the field named. */
public class FieldValidationException extends BusinessException {

    private final String field;

    public FieldValidationException(String field, String message) {
        super(ErrorCode.VALIDATION_ERROR, message);
        this.field = field;
    }

    public String getField() {
        return field;
    }
}
