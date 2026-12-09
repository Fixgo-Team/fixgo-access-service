package co.fixgo.access.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import co.fixgo.access.model.Language;
import co.fixgo.access.model.Theme;
import jakarta.validation.constraints.NotNull;

/** Interface language and theme preferences (RF6.1, RF6.2). */
public record UpdatePreferencesRequest(@Schema(description = "es or en") @NotNull Language language, @NotNull Theme theme) {
}
