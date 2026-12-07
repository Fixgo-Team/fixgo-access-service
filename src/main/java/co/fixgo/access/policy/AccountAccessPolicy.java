package co.fixgo.access.policy;

import co.fixgo.access.exception.AccountNotActiveException;
import co.fixgo.access.exception.BusinessException;
import co.fixgo.access.exception.InvalidCredentialsException;
import co.fixgo.access.model.AccountStatus;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Who may sign in once the password is right. Without a verified email nobody does (RF1.1); suspended and
 * deactivated accounts do not (RF1.6, RNF-15). An anonymized account looks like one that does not exist.
 */
@Component
public class AccountAccessPolicy {

    /** @return why the login is refused, or empty if it is allowed */
    public Optional<BusinessException> refusal(AccountStatus status, boolean emailVerified) {
        return switch (status) {
            case ANONYMIZED -> Optional.of(new InvalidCredentialsException());
            case SUSPENDED -> Optional.of(new AccountNotActiveException("Your account is suspended"));
            case DEACTIVATED -> Optional.of(new AccountNotActiveException("Your account is deactivated"));
            case PENDING_VERIFICATION, ACTIVE -> emailVerified
                ? Optional.empty()
                : Optional.of(new AccountNotActiveException("Verify your email before signing in"));
        };
    }
}
