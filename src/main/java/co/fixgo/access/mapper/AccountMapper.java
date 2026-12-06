package co.fixgo.access.mapper;

import co.fixgo.access.dto.AccountResponse;
import co.fixgo.access.dto.AccountSummaryResponse;
import co.fixgo.access.model.Account;
import org.springframework.stereotype.Component;

/** Account entity to DTO. Creating an Account is the registration service's job (needs role and Firebase uid). */
@Component
public class AccountMapper {

    public AccountResponse toResponse(Account account) {
        return new AccountResponse(
            account.getId(),
            account.getEmail(),
            account.getUsername(),
            account.getDocumentType(),
            account.getDocumentNumber(),
            account.getRole().getName(),
            account.getStatus(),
            account.getLanguage(),
            account.getTheme());
    }

    public AccountSummaryResponse toSummary(Account account) {
        return new AccountSummaryResponse(
            account.getId(),
            account.getUsername(),
            account.getRole().getName(),
            account.getStatus());
    }
}
