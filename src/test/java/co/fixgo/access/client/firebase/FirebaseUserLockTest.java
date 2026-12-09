package co.fixgo.access.client.firebase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import co.fixgo.access.exception.ExternalServiceException;
import com.google.firebase.ErrorCode;
import com.google.firebase.auth.AuthErrorCode;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.UserRecord;
import java.lang.reflect.Field;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class FirebaseUserLockTest {

    private FirebaseAuth auth;
    private FirebaseUserLock lock;

    @BeforeEach
    void setUp() {
        auth = mock(FirebaseAuth.class);
        lock = new FirebaseUserLock(auth);
    }

    private static FirebaseAuthException failure(AuthErrorCode code) {
        return new FirebaseAuthException(ErrorCode.UNKNOWN, "detail", null, null, code);
    }

    /** The SDK exposes the pending changes only inside its own package: read the map it serializes. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> changes(UserRecord.UpdateRequest request) throws Exception {
        Field field = UserRecord.UpdateRequest.class.getDeclaredField("properties");
        field.setAccessible(true);
        return (Map<String, Object>) field.get(request);
    }

    private UserRecord.UpdateRequest sentRequest() throws Exception {
        ArgumentCaptor<UserRecord.UpdateRequest> request = ArgumentCaptor.forClass(UserRecord.UpdateRequest.class);
        verify(auth).updateUser(request.capture());
        return request.getValue();
    }

    @Test
    void disablingTheUserSetsTheDisabledFlag() throws Exception {
        lock.disableUser("uid-1");

        Map<String, Object> changes = changes(sentRequest());
        assertThat(changes).containsEntry("localId", "uid-1").containsValue(true);
    }

    @Test
    void enablingTheUserClearsTheDisabledFlag() throws Exception {
        lock.enableUser("uid-1");

        Map<String, Object> changes = changes(sentRequest());
        assertThat(changes).containsEntry("localId", "uid-1").containsValue(false).doesNotContainValue(true);
    }

    @Test
    void anUnknownUserIsNotAnError() throws Exception {
        doThrow(failure(AuthErrorCode.USER_NOT_FOUND)).when(auth).updateUser(org.mockito.ArgumentMatchers.any());

        assertThatCode(() -> lock.disableUser("gone")).doesNotThrowAnyException();
        assertThatCode(() -> lock.enableUser("gone")).doesNotThrowAnyException();
    }

    @Test
    void anyOtherFailureIsAnUnavailableProvider() throws Exception {
        doThrow(failure(null)).when(auth).updateUser(org.mockito.ArgumentMatchers.any());

        assertThatThrownBy(() -> lock.disableUser("uid-1")).isInstanceOf(ExternalServiceException.class)
            .hasMessage("Identity provider is unavailable");
        assertThatThrownBy(() -> lock.enableUser("uid-1")).isInstanceOf(ExternalServiceException.class);
    }
}
