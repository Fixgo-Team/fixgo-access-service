package co.fixgo.access.client.firebase;

import co.fixgo.access.client.IdentityProvider;
import co.fixgo.access.config.ConditionalOnIntegration;
import co.fixgo.access.config.FirebaseProperties;
import co.fixgo.access.exception.ConflictException;
import co.fixgo.access.exception.ExternalServiceException;
import com.google.firebase.auth.ActionCodeSettings;
import com.google.firebase.auth.AuthErrorCode;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.UserRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Firebase Authentication adapter of the registration port (RF1.1): creates and deletes users and generates the
 * email verification link. Only the error code is logged: never the email, the password or the link.
 */
@Component
@ConditionalOnIntegration(port = "identity", mode = "real")
public class FirebaseIdentityProvider implements IdentityProvider {

    private static final Logger log = LoggerFactory.getLogger(FirebaseIdentityProvider.class);

    private final FirebaseAuth auth;
    private final FirebaseProperties properties;

    public FirebaseIdentityProvider(FirebaseAuth auth, FirebaseProperties properties) {
        this.auth = auth;
        this.properties = properties;
    }

    @Override
    public String createUser(String email, String password) {
        UserRecord.CreateRequest request = new UserRecord.CreateRequest()
            .setEmail(email)
            .setPassword(password)
            .setEmailVerified(false);
        try {
            return auth.createUser(request).getUid();
        } catch (FirebaseAuthException e) {
            if (e.getAuthErrorCode() == AuthErrorCode.EMAIL_ALREADY_EXISTS) {
                throw new ConflictException("Email already registered");
            }
            throw unavailable("createUser", e);
        }
    }

    @Override
    public String verificationLink(String email) {
        try {
            if (properties.hasVerificationContinueUrl()) {
                ActionCodeSettings settings = ActionCodeSettings.builder()
                    .setUrl(properties.verificationContinueUrl())
                    .build();
                return auth.generateEmailVerificationLink(email, settings);
            }
            return auth.generateEmailVerificationLink(email);
        } catch (FirebaseAuthException e) {
            throw unavailable("verificationLink", e);
        }
    }

    @Override
    public void deleteUser(String uid) {
        try {
            auth.deleteUser(uid);
        } catch (FirebaseAuthException e) {
            if (e.getAuthErrorCode() == AuthErrorCode.USER_NOT_FOUND) {
                return;
            }
            throw unavailable("deleteUser", e);
        }
    }

    private static ExternalServiceException unavailable(String operation, FirebaseAuthException e) {
        log.warn("Identity provider call {} failed: {}", operation,
            e.getAuthErrorCode() != null ? e.getAuthErrorCode() : e.getErrorCode());
        return new ExternalServiceException("Identity provider is unavailable");
    }
}
