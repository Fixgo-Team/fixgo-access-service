package co.fixgo.access.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Documentation-only description of the standard error body (RFC 9457) so it shows in the OpenAPI contract.
 * The real body is built by {@code ProblemDetails}.
 */
@Schema(description = "Standard error response (application/problem+json)")
public record ErrorResponse(
    @Schema(example = "about:blank") String type,
    @Schema(example = "Validation failed") String title,
    @Schema(example = "400") int status,
    @Schema(example = "One or more fields are invalid") String detail,
    @Schema(example = "/api/auth/register") String instance,
    @Schema(description = "Stable machine-readable code", example = "VALIDATION_ERROR") String code,
    @Schema(example = "2026-12-06T10:00:00Z") String timestamp,
    @Schema(description = "Only present on validation errors") List<FieldError> errors
) {

    @Schema(name = "FieldError")
    public record FieldError(@Schema(example = "password") String field,
                             @Schema(example = "must contain at least one letter and one number") String message) {
    }
}
