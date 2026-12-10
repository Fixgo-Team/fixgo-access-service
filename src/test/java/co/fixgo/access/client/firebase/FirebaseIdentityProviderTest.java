package co.fixgo.access.client.firebase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.fixgo.access.config.FirebaseProperties;
import co.fixgo.access.exception.ConflictException;
import co.fixgo.access.exception.ExternalServiceException;
import com.google.firebase.ErrorCode;
import com.google.firebase.auth.ActionCodeSettings;
import com.google.firebase.auth.AuthErrorCode;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.UserRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class FirebaseIdentityProviderTest {

    private static final String EMAIL = "ana@example.com";
    private static final String PASSWORD = "secret-pass-1";

    private FirebaseAuth auth;
    private FirebaseIdentityProvider provider;

    @BeforeEach
    void setUp() {
        auth = mock(FirebaseAuth.class);
        provider = new FirebaseIdentityProvider(auth, new FirebaseProperties("demo", null, null, null, null));
    }

    private static FirebaseAuthException failure(AuthErrorCode code) {
        return new FirebaseAuthException(ErrorCode.UNKNOWN, "detail with " + EMAIL + " " + PASSWORD, null, null, code);
    }

    @Test
    void createUserReturnsTheUidOfAnUnverifiedUser() throws Exception {
        UserRecord record = mock(UserRecord.class);
        when(record.getUid()).thenReturn("uid-1");
        when(auth.createUser(any(UserRecord.CreateRequest.class))).thenReturn(record);

        assertThat(provider.createUser(EMAIL, PASSWORD)).isEqualTo("uid-1");

        verify(auth).createUser(any(UserRecord.CreateRequest.class));
    }

    @Test
    void aDuplicatedEmailIsAConflictWithoutDetails() throws Exception {
        when(auth.createUser(any(UserRecord.CreateRequest.class)))
            .thenThrow(failure(AuthErrorCode.EMAIL_ALREADY_EXISTS));

        assertThatThrownBy(() -> provider.createUser(EMAIL, PASSWORD)).isInstanceOf(ConflictException.class)
            .hasMessage("Email already registered");
    }

    @Test
    void anyOtherFailureIsAnUnavailableProviderThatDoesNotLeakTheCause() throws Exception {
        when(auth.createUser(any(UserRecord.CreateRequest.class))).thenThrow(failure(null));

        assertThatThrownBy(() -> provider.createUser(EMAIL, PASSWORD)).isInstanceOf(ExternalServiceException.class)
            .hasMessage("Identity provider is unavailable")
            .satisfies(e -> assertThat(e).hasNoCause());
    }

    @Test
    void theVerificationLinkUsesTheProjectDefaultWhenNoUrlIsConfigured() throws Exception {
        when(auth.generateEmailVerificationLink(EMAIL)).thenReturn("https://link/1");

        assertThat(provider.verificationLink(EMAIL)).isEqualTo("https://link/1");
        verify(auth, never()).generateEmailVerificationLink(anyString(), any(ActionCodeSettings.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void theVerificationLinkSendsTheUserBackToTheConfiguredUrl() throws Exception {
        provider = new FirebaseIdentityProvider(auth, new FirebaseProperties("demo", null, "https://app.example/ok", null, null));
        when(auth.generateEmailVerificationLink(anyString(), any(ActionCodeSettings.class)))
            .thenReturn("https://link/2");

        assertThat(provider.verificationLink(EMAIL)).isEqualTo("https://link/2");

        ArgumentCaptor<ActionCodeSettings> settings = ArgumentCaptor.forClass(ActionCodeSettings.class);
        verify(auth).generateEmailVerificationLink(anyString(), settings.capture());
        // The SDK exposes the settings only inside its own package: read the field it serializes.
        java.lang.reflect.Field field = ActionCodeSettings.class.getDeclaredField("properties");
        field.setAccessible(true);
        assertThat((java.util.Map<String, Object>) field.get(settings.getValue())).containsEntry("continueUrl",
            "https://app.example/ok");
    }

    @Test
    void aFailureGeneratingTheLinkIsAnUnavailableProvider() throws Exception {
        when(auth.generateEmailVerificationLink(EMAIL)).thenThrow(failure(AuthErrorCode.USER_NOT_FOUND));

        assertThatThrownBy(() -> provider.verificationLink(EMAIL)).isInstanceOf(ExternalServiceException.class)
            .hasMessageNotContaining(EMAIL);
    }

    @Test
    void deletingAnUnknownUserIsNotAnError() throws Exception {
        org.mockito.Mockito.doThrow(failure(AuthErrorCode.USER_NOT_FOUND)).when(auth).deleteUser("gone");

        assertThatCode(() -> provider.deleteUser("gone")).doesNotThrowAnyException();
    }

    @Test
    void deletingAUserCallsTheProvider() throws Exception {
        provider.deleteUser("uid-1");

        verify(auth).deleteUser("uid-1");
    }

    @Test
    void aFailureDeletingTheUserIsReported() throws Exception {
        org.mockito.Mockito.doThrow(failure(null)).when(auth).deleteUser("uid-1");

        assertThatThrownBy(() -> provider.deleteUser("uid-1")).isInstanceOf(ExternalServiceException.class);
    }

    @Test
    void theRoleGoesInTheRoleClaimOfTheUser() throws Exception {
        provider.assignRole("uid-1", "PROVIDER");

        verify(auth).setCustomUserClaims("uid-1", java.util.Map.of("role", "PROVIDER"));
    }

    @Test
    void onlyTheThreeRolesCanBeAssigned() throws Exception {
        for (String role : new String[] {"client", "OWNER", "", null}) {
            assertThatThrownBy(() -> provider.assignRole("uid-1", role)).isInstanceOf(IllegalArgumentException.class);
        }
        verify(auth, never()).setCustomUserClaims(anyString(), any());
    }

    @Test
    void aFailureAssigningTheRoleIsAnUnavailableProvider() throws Exception {
        org.mockito.Mockito.doThrow(failure(AuthErrorCode.USER_NOT_FOUND)).when(auth)
            .setCustomUserClaims(anyString(), any());

        assertThatThrownBy(() -> provider.assignRole("uid-1", "CLIENT")).isInstanceOf(ExternalServiceException.class)
            .hasMessage("Identity provider is unavailable");
    }

    @Test
    void theEmailIsMarkedAsVerifiedThroughAnUpdateOfTheUser() throws Exception {
        provider.markEmailVerified("uid-1");

        org.mockito.ArgumentCaptor<com.google.firebase.auth.UserRecord.UpdateRequest> request =
            org.mockito.ArgumentCaptor.forClass(com.google.firebase.auth.UserRecord.UpdateRequest.class);
        verify(auth).updateUser(request.capture());
        // getProperties is not public: the request is read through its fields.\n        assertThat((String) org.springframework.test.util.ReflectionTestUtils.getField(request.getValue(), "uid"))\n            .isEqualTo("uid-1");\n        assertThat((java.util.Map<?, ?>) org.springframework.test.util.ReflectionTestUtils.getField(request.getValue(),\n            "properties")).containsEntry("emailVerified", true);
    }

    @Test
    void aFailureMarkingTheEmailAsVerifiedIsAnUnavailableProvider() throws Exception {
        org.mockito.Mockito.doThrow(failure(AuthErrorCode.USER_NOT_FOUND)).when(auth)
            .updateUser(any(com.google.firebase.auth.UserRecord.UpdateRequest.class));

        assertThatThrownBy(() -> provider.markEmailVerified("uid-1")).isInstanceOf(ExternalServiceException.class)
            .hasMessage("Identity provider is unavailable");
    }
}
