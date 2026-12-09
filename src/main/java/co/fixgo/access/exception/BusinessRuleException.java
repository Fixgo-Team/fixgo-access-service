package co.fixgo.access.exception;

/** A well-formed request that breaks a business rule (for example RN-10). HTTP 422. */
public class BusinessRuleException extends BusinessException {

    public BusinessRuleException(String message) {
        super(ErrorCode.BUSINESS_RULE_VIOLATION, message);
    }
}
