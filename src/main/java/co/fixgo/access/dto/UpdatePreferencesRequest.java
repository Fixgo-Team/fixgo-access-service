package co.fixgo.access.dto;

import co.fixgo.access.model.Language;
import co.fixgo.access.model.Theme;
import jakarta.validation.constraints.NotNull;

/** Interface language and theme preferences (RF6.1, RF6.2). */
public record UpdatePreferencesRequest(@NotNull Language language, @NotNull Theme theme) {
}
