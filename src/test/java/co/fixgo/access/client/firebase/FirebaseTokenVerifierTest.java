package co.fixgo.access.client.firebase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.fixgo.access.client.TokenVerifier.VerifiedToken;
import co.fixgo.access.exception.ExternalServiceException;
import com.google.firebase.ErrorCode;
import com.google.firebase.auth.AuthErrorCode;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.FirebaseToken;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FirebaseTokenVerifierTest {

    private static final String TOKEN = "header.payload.signature-not-a-real-token";

    private FirebaseAuth auth;
    private FirebaseTokenVerifier verifier;

    @BeforeEach
    void setUp() {
        auth = mock(FirebaseAuth.class);
        verifier = new FirebaseTokenVerifier(auth);
    }

    private static FirebaseAuthException failure(AuthErrorCode code) {
        return new FirebaseAuthException(ErrorCode.UNKNOWN, "detail with " + TOKEN, null, null, code);
    }

    private FirebaseToken tokenWith(Map<String, Object> claims) throws Exception {
        FirebaseToken token = mock(FirebaseToken.class);
        when(token.getUid()).thenReturn("uid-1");
        when(token.getClaims()).thenReturn(claims);
        when(auth.verifyIdToken(TOKEN)).thenReturn(token);
        return token;
    }

    @Test
    void aValidTokenGivesTheUidAndTheRoleClaim() throws Exception {
        tokenWith(Map.of("role", "ADMIN"));

        assertThat(verifier.verify(TOKEN)).contains(new VerifiedToken("uid-1", "ADMIN"));
    }

    @Test
    void aTokenWithoutTheRoleClaimOrWithAnotherKindOfValueHasNoRole() throws Exception {
        tokenWith(Map.of("email_verified", true));
        assertThat(verifier.verify(TOKEN)).contains(new VerifiedToken("uid-1", null));

        tokenWith(Map.of("role", 7));
        assertThat(verifier.verify(TOKEN)).contains(new VerifiedToken("uid-1", null));
    }

    @Test
    void aBlankTokenIsRefusedWithoutCallingTheProvider() throws Exception {
        assertThat(verifier.verify(null)).isEmpty();
        assertThat(verifier.verify("  ")).isEmpty();

        verify(auth, never()).verifyIdToken(anyString());
    }

    @Test
    void aForgedOrExpiredTokenIsJustNotAuthenticated() throws Exception {
        when(auth.verifyIdToken(TOKEN)).thenThrow(failure(AuthErrorCode.INVALID_ID_TOKEN));
        assertThat(verifier.verify(TOKEN)).isEmpty();

        org.mockito.Mockito.doThrow(failure(AuthErrorCode.EXPIRED_ID_TOKEN)).when(auth).verifyIdToken(TOKEN);
        assertThat(verifier.verify(TOKEN)).isEmpty();

        org.mockito.Mockito.doThrow(new IllegalArgumentException("malformed")).when(auth).verifyIdToken(TOKEN);
        assertThat(verifier.verify(TOKEN)).isEmpty();
    }

    @Test
    void ifTheProviderCannotBeReachedItIsAnUnavailableProviderThatDoesNotLeakTheToken() throws Exception {
        when(auth.verifyIdToken(TOKEN)).thenThrow(failure(AuthErrorCode.CERTIFICATE_FETCH_FAILED));

        assertThatThrownBy(() -> verifier.verify(TOKEN)).isInstanceOf(ExternalServiceException.class)
            .hasMessage("Identity provider is unavailable").hasMessageNotContaining(TOKEN)
            .satisfies(e -> assertThat(e).hasNoCause());
    }

    @Test
    void anUnknownKindOfFailureIsAlsoAnUnavailableProvider() throws Exception {
        when(auth.verifyIdToken(TOKEN)).thenThrow(failure(null));

        assertThatThrownBy(() -> verifier.verify(TOKEN)).isInstanceOf(ExternalServiceException.class);
    }
}
