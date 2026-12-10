package co.fixgo.access.dto;

import co.fixgo.access.model.AccountStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/** Result of creating an administrator. Deliberately small: no document, password or provider UID. */
@Schema(description = "Administrator account created; it is ACTIVE and its email is already verified")
public record AdministratorResponse(Long id, String email, String username, AccountStatus status) {
}
