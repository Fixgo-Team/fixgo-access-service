package co.fixgo.access.dto;

import co.fixgo.access.model.AccountStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/** Result of a registration. Deliberately small: no document, phone, password or provider UID. */
@Schema(description = "Account created; it stays PENDING_VERIFICATION until the email is verified")
public record RegisterResponse(Long id, String email, String username, AccountStatus status) {
}
