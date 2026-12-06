package co.fixgo.access.dto;

import co.fixgo.access.model.AccountStatus;

/** Minimal account view for other services checking an account (RNF-15). */
public record AccountSummaryResponse(Long id, String username, String role, AccountStatus status) {
}
