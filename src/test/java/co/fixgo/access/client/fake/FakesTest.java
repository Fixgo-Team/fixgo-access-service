package co.fixgo.access.client.fake;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.fixgo.access.client.ClientProfileGateway.NewClientProfile;
import co.fixgo.access.client.VerificationEmailSender.VerificationEmail;
import co.fixgo.access.exception.ConflictException;
import co.fixgo.access.exception.ExternalServiceException;
import org.junit.jupiter.api.Test;

class FakesTest {

    @Test
    void identityProviderCreatesRejectsDuplicatesAndDeletes() {
        FakeIdentityProvider idp = new FakeIdentityProvider();
        String uid = idp.createUser("Ana@Example.com", "claveSegura1");
        assertThat(idp.contains(uid)).isTrue();
        assertThat(idp.createUser("otra@example.com", "claveSegura1")).isNotEqualTo(uid);

        assertThatThrownBy(() -> idp.createUser("ana@example.com", "claveSegura1"))
            .isInstanceOf(ConflictException.class);

        idp.deleteUser(uid);
        idp.deleteUser(uid); // idempotent
        assertThat(idp.contains(uid)).isFalse();
        assertThat(idp.size()).isEqualTo(1);
    }

    @Test
    void identityProviderFailsOnlyTheArmedCall() {
        FakeIdentityProvider idp = new FakeIdentityProvider();
        idp.failNextCallWith(new ExternalServiceException("firebase timed out"));
        assertThatThrownBy(() -> idp.createUser("a@example.com", "claveSegura1"))
            .isInstanceOf(ExternalServiceException.class);
        assertThat(idp.createUser("a@example.com", "claveSegura1")).isNotBlank();
        idp.failNextCallWith(new ExternalServiceException("down"));
        assertThatThrownBy(() -> idp.deleteUser("x")).isInstanceOf(ExternalServiceException.class);
    }

    @Test
    void identityProviderVerifiesCredentialsAndKeepsTokensOutOfToString() {
        FakeIdentityProvider idp = new FakeIdentityProvider();
        String uid = idp.createUser("ana@example.com", "claveSegura1");

        var session = idp.verify("Ana@Example.com", "claveSegura1").orElseThrow();
        assertThat(session.uid()).isEqualTo(uid);
        assertThat(session.toString()).doesNotContain(session.idToken()).doesNotContain(session.refreshToken());
        assertThat(idp.verify("ana@example.com", "otraClave1")).isEmpty();
        assertThat(idp.verify("nadie@example.com", "claveSegura1")).isEmpty();

        idp.deleteUser(uid);
        assertThat(idp.verify("ana@example.com", "claveSegura1")).isEmpty();
    }

    @Test
    void aDisabledUserCannotSignInUntilEnabledAgain() {
        FakeIdentityProvider idp = new FakeIdentityProvider();
        String uid = idp.createUser("ana@example.com", "claveSegura1");

        idp.disableUser(uid);
        idp.disableUser(uid); // idempotent
        assertThat(idp.verify("ana@example.com", "claveSegura1")).isEmpty();

        idp.enableUser(uid);
        idp.enableUser(uid);
        assertThat(idp.verify("ana@example.com", "claveSegura1")).isPresent();

        idp.disableUser("unknown");
        idp.enableUser("unknown");
        assertThat(idp.isDisabled("unknown")).isFalse();
    }

    @Test
    void profileGatewayCreatesRejectsDuplicatesAndDeletes() {
        FakeClientProfileGateway gateway = new FakeClientProfileGateway();
        gateway.createProfile(new NewClientProfile(7L, "Ana Perez", "3000000000"));
        assertThat(gateway.contains(7L)).isTrue();
        assertThatThrownBy(() -> gateway.createProfile(new NewClientProfile(7L, "Otra", "3111111111")))
            .isInstanceOf(ConflictException.class);

        assertThat(gateway.deleteProfile(7L)).isEqualTo(co.fixgo.access.client.ClientProfileGateway.DeleteResult.DELETED);
        assertThat(gateway.deleteProfile(7L)).as("idempotent")
            .isEqualTo(co.fixgo.access.client.ClientProfileGateway.DeleteResult.NOT_FOUND);
        assertThat(gateway.size()).isZero();

        gateway.failNextCallWith(new ExternalServiceException("client-service timed out"));
        assertThatThrownBy(() -> gateway.createProfile(new NewClientProfile(8L, "Ana", "3000000000")))
            .isInstanceOf(ExternalServiceException.class);
        gateway.failNextCallWith(new ExternalServiceException("down"));
        assertThatThrownBy(() -> gateway.deleteProfile(8L)).isInstanceOf(ExternalServiceException.class);
    }

    @Test
    void emailSenderKeepsEmailsAndCanFail() {
        FakeVerificationEmailSender sender = new FakeVerificationEmailSender();
        sender.send(new VerificationEmail("ana@example.com", "https://example.test/verify?code=abc"));
        assertThat(sender.sent()).hasSize(1);
        assertThat(sender.sent().get(0).recipient()).isEqualTo("ana@example.com");

        sender.failNextCallWith(new ExternalServiceException("notification-service timed out"));
        assertThatThrownBy(() -> sender.send(new VerificationEmail("b@example.com", "l")))
            .isInstanceOf(ExternalServiceException.class);
        assertThat(sender.sent()).hasSize(1);
    }

    @Test
    void sensitiveValuesNeverAppearInToString() {
        assertThat(new NewClientProfile(7L, "Ana Perez", "3000000000").toString()).doesNotContain("3000000000");
        assertThat(new VerificationEmail("ana@example.com", "https://example.test/verify?code=abc").toString())
            .doesNotContain("code=abc");
    }

    @Test
    void aTokenIssuedAtLoginIsVerifiedWithTheUidAndTheCurrentRole() {
        FakeIdentityProvider idp = new FakeIdentityProvider();
        String uid = idp.createUser("ana@example.com", "claveSegura1");
        String token = idp.verify("ana@example.com", "claveSegura1").orElseThrow().idToken();

        assertThat(idp.verify(token)).contains(new co.fixgo.access.client.TokenVerifier.VerifiedToken(uid, null));
        idp.assignRole(uid, "ADMIN");
        assertThat(idp.verify(token).orElseThrow().role()).isEqualTo("ADMIN");

        assertThat(idp.verify("fake-id-token-999")).isEmpty();
        assertThat(idp.verify((String) null)).isEmpty();
        idp.failNextCallWith(new co.fixgo.access.exception.ExternalServiceException("down"));
        assertThatThrownBy(() -> idp.verify(token))
            .isInstanceOf(co.fixgo.access.exception.ExternalServiceException.class);

        idp.deleteUser(uid);
        assertThat(idp.verify(token)).isEmpty();
    }

    @Test
    void theEmailCanBeMarkedAsVerifiedByThePlatform() {
        FakeIdentityProvider idp = new FakeIdentityProvider();
        String uid = idp.createUser("admin@example.com", "claveSegura1");
        assertThat(idp.verify("admin@example.com", "claveSegura1").orElseThrow().emailVerified()).isFalse();

        idp.markEmailVerified(uid);
        idp.markEmailVerified(uid); // idempotent
        idp.markEmailVerified("unknown");

        assertThat(idp.verify("admin@example.com", "claveSegura1").orElseThrow().emailVerified()).isTrue();
        idp.failNextCallWith(new co.fixgo.access.exception.ExternalServiceException("down"));
        assertThatThrownBy(() -> idp.markEmailVerified(uid))
            .isInstanceOf(co.fixgo.access.exception.ExternalServiceException.class);
    }

    @Test
    void theRoleIsKeptPerUserAndForgottenWhenTheUserIsDeleted() {
        FakeIdentityProvider idp = new FakeIdentityProvider();
        String uid = idp.createUser("ana@example.com", "claveSegura1");

        idp.assignRole(uid, "CLIENT");
        idp.assignRole(uid, "CLIENT"); // idempotent
        assertThat(idp.roleOf(uid)).isEqualTo("CLIENT");
        assertThat(idp.assignedRoles()).containsExactly("CLIENT");

        idp.assignRole("unknown", "ADMIN");
        assertThat(idp.roleOf("unknown")).isNull();
        assertThatThrownBy(() -> idp.assignRole(uid, "OWNER")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> idp.assignRole(uid, null)).isInstanceOf(IllegalArgumentException.class);

        idp.deleteUser(uid);
        assertThat(idp.roleOf(uid)).isNull();
    }
}
