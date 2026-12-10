package co.fixgo.access.client.firebase;

import co.fixgo.access.client.TokenVerifier;
import co.fixgo.access.config.ConditionalOnIntegration;
import co.fixgo.access.exception.ExternalServiceException;
import com.google.firebase.auth.AuthErrorCode;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.FirebaseToken;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Token check with the Firebase Admin SDK ({@code verifyIdToken}: signature against Google's public keys, expiry,
 * issuer and audience of the project). The tokens are never logged, only the kind of error.
 */
@Component
@ConditionalOnIntegration(port = "identity", mode = "real")
public class FirebaseTokenVerifier implements TokenVerifier {

    private static final Logger log = LoggerFactory.getLogger(FirebaseTokenVerifier.class);

    /** The token itself is wrong: the caller is simply not authenticated. */
    private static final Set<AuthErrorCode> BAD_TOKEN = Set.of(AuthErrorCode.INVALID_ID_TOKEN,
        AuthErrorCode.EXPIRED_ID_TOKEN);

    private final FirebaseAuth auth;

    public FirebaseTokenVerifier(FirebaseAuth auth) {
        this.auth = auth;
    }

    @Override
    public Optional<VerifiedToken> verify(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        try {
            FirebaseToken verified = auth.verifyIdToken(token);
            Object role = verified.getClaims().get(FirebaseIdentityProvider.ROLE_CLAIM);
            return Optional.of(new VerifiedToken(verified.getUid(), role instanceof String r ? r : null));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        } catch (FirebaseAuthException e) {
            // Set.of(...).contains(null) throws: an error without a code is not a bad token, it is a failure.
            if (e.getAuthErrorCode() != null && BAD_TOKEN.contains(e.getAuthErrorCode())) {
                return Optional.empty();
            }
            log.warn("Token check failed: {}", e.getAuthErrorCode() != null ? e.getAuthErrorCode() : e.getErrorCode());
            throw new ExternalServiceException("Identity provider is unavailable");
        }
    }
}
