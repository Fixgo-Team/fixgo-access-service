package co.fixgo.access.dto;

import co.fixgo.access.model.AccountStatus;
import co.fixgo.access.model.DocumentType;
import co.fixgo.access.model.Language;
import co.fixgo.access.model.Theme;

public record AccountResponse(
    Long id,
    String email,
    String username,
    DocumentType documentType,
    String documentNumber,
    String role,
    AccountStatus status,
    Language language,
    Theme theme
) {
}
