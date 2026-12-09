package co.fixgo.access.client.firebase;

import co.fixgo.access.client.IdentityUserLock;
import co.fixgo.access.config.ConditionalOnIntegration;
import co.fixgo.access.exception.ExternalServiceException;
import com.google.firebase.auth.AuthErrorCode;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.UserRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Enforces the login lock where the credentials live (RF1.2, RNF-18): a disabled user cannot sign in to Firebase, not
 * even directly. Both calls are idempotent and an unknown uid is not an error.
 */
@Component
@ConditionalOnIntegration(port = "identity", mode = "real")
public class FirebaseUserLock implements IdentityUserLock {

    private static final Logger log = LoggerFactory.getLogger(FirebaseUserLock.class);

    private final FirebaseAuth auth;

    public FirebaseUserLock(FirebaseAuth auth) {
        this.auth = auth;
    }

    @Override
    public void disableUser(String uid) {
        setDisabled(uid, true);
    }

    @Override
    public void enableUser(String uid) {
        setDisabled(uid, false);
    }

    private void setDisabled(String uid, boolean disabled) {
        try {
            auth.updateUser(new UserRecord.UpdateRequest(uid).setDisabled(disabled));
        } catch (FirebaseAuthException e) {
            if (e.getAuthErrorCode() == AuthErrorCode.USER_NOT_FOUND) {
                return;
            }
            log.warn("Identity provider call {} failed: {}", disabled ? "disableUser" : "enableUser",
                e.getAuthErrorCode() != null ? e.getAuthErrorCode() : e.getErrorCode());
            throw new ExternalServiceException("Identity provider is unavailable");
        }
    }
}
