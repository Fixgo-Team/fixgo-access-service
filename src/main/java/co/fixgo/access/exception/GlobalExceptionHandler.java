package co.fixgo.access.exception;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import tools.jackson.databind.exc.InvalidFormatException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Translates exceptions into the standard error response. Never leaks internal details. */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(FieldValidationException.class)
    ResponseEntity<ProblemDetail> handleFieldValidation(FieldValidationException ex, HttpServletRequest request) {
        return validation(List.of(new ProblemDetails.FieldError(ex.getField(), ex.getMessage())),
            request.getRequestURI());
    }

    @ExceptionHandler(BusinessException.class)
    ResponseEntity<ProblemDetail> handleBusiness(BusinessException ex, HttpServletRequest request) {
        ErrorCode code = ex.getCode();
        ProblemDetail pd = ProblemDetails.of(code, ex.getMessage(), request.getRequestURI());
        return ResponseEntity.status(code.status()).body(pd);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<ProblemDetail> handleConstraintViolation(ConstraintViolationException ex,
                                                            HttpServletRequest request) {
        List<ProblemDetails.FieldError> errors = ex.getConstraintViolations().stream()
            .map(v -> new ProblemDetails.FieldError(v.getPropertyPath().toString(), v.getMessage()))
            .toList();
        return validation(errors, request.getRequestURI());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ProblemDetail> handleTypeMismatch(MethodArgumentTypeMismatchException ex,
                                                     HttpServletRequest request) {
        ProblemDetail pd = ProblemDetails.of(ErrorCode.BAD_REQUEST,
            "Invalid value for parameter '" + ex.getName() + "'", request.getRequestURI());
        return ResponseEntity.badRequest().body(pd);
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ProblemDetail> handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        ProblemDetail pd = ProblemDetails.of(ErrorCode.FORBIDDEN, "You do not have permission to do this",
            request.getRequestURI());
        return ResponseEntity.status(ErrorCode.FORBIDDEN.status()).body(pd);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error("Unexpected error on {}", request.getRequestURI(), ex);
        ProblemDetail pd = ProblemDetails.of(ErrorCode.INTERNAL_ERROR, "An unexpected error occurred",
            request.getRequestURI());
        return ResponseEntity.status(ErrorCode.INTERNAL_ERROR.status()).body(pd);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<ProblemDetails.FieldError> errors = ex.getBindingResult().getAllErrors().stream()
            .map(e -> new ProblemDetails.FieldError(
                e instanceof FieldError fe ? fe.getField() : e.getObjectName(), e.getDefaultMessage()))
            .toList();
        return ResponseEntity.badRequest().body(validationBody(errors, path(request)));
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<ProblemDetails.FieldError> errors = ex.getParameterValidationResults().stream()
            .flatMap(r -> r.getResolvableErrors().stream()
                .map(e -> new ProblemDetails.FieldError(
                    r.getMethodParameter().getParameterName(), e.getDefaultMessage())))
            .toList();
        return ResponseEntity.badRequest().body(validationBody(errors, path(request)));
    }

    /** RN-10: a document type outside CC, CE and PASSPORT (for example tarjeta de identidad) gets a clear message. */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (ex.getCause() instanceof InvalidFormatException ife && ife.getPath().stream()
                .anyMatch(ref -> "documentType".equals(ref.getPropertyName()))) {
            List<ProblemDetails.FieldError> errors = List.of(new ProblemDetails.FieldError("documentType",
                "document type not accepted: use CC, CE or PASSPORT (tarjeta de identidad is not accepted)"));
            return ResponseEntity.badRequest().body(validationBody(errors, path(request)));
        }
        return handleExceptionInternal(ex, null, headers, status, request);
    }

    /** Fallback for every other Spring MVC error (unreadable JSON, wrong method, ...): keep status, use our format. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
            HttpStatusCode statusCode, WebRequest request) {
        ErrorCode code = statusCode.value() == 400 ? ErrorCode.BAD_REQUEST
            : statusCode.is5xxServerError() ? ErrorCode.INTERNAL_ERROR : ErrorCode.BAD_REQUEST;
        ProblemDetail pd = ProblemDetails.of(code, code.title(), path(request));
        pd.setStatus(statusCode.value());
        return ResponseEntity.status(statusCode).headers(headers).body(pd);
    }

    private ResponseEntity<ProblemDetail> validation(List<ProblemDetails.FieldError> errors, String instance) {
        return ResponseEntity.badRequest().body(validationBody(errors, instance));
    }

    private ProblemDetail validationBody(List<ProblemDetails.FieldError> errors, String instance) {
        return ProblemDetails.withFieldErrors(ErrorCode.VALIDATION_ERROR,
            "One or more fields are invalid", instance, errors);
    }

    private String path(WebRequest request) {
        return request instanceof ServletWebRequest swr ? swr.getRequest().getRequestURI() : null;
    }
}
