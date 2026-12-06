package co.fixgo.access.exception;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import org.springframework.http.ProblemDetail;

/** Builds the standard error body (RFC 9457 ProblemDetail plus "code", "timestamp" and "errors"). */
public final class ProblemDetails {

    private ProblemDetails() {
    }

    public static ProblemDetail of(ErrorCode code, String detail, String instance) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(code.status(), detail);
        pd.setTitle(code.title());
        if (instance != null) {
            pd.setInstance(URI.create(instance));
        }
        pd.setProperty("code", code.name());
        pd.setProperty("timestamp", Instant.now().toString());
        return pd;
    }

    public static ProblemDetail withFieldErrors(ErrorCode code, String detail, String instance,
                                                List<FieldError> errors) {
        ProblemDetail pd = of(code, detail, instance);
        pd.setProperty("errors", errors);
        return pd;
    }

    public record FieldError(String field, String message) {
    }
}
