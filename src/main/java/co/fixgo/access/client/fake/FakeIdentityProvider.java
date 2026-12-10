package co.fixgo.access.client.fake;

import co.fixgo.access.client.CredentialVerifier;
import co.fixgo.access.client.IdentityProvider;
import co.fixgo.access.client.IdentityUserLock;
import co.fixgo.access.client.TokenVerifier;
import co.fixgo.access.exception.ConflictException;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import co.fixgo.access.config.ConditionalOnIntegration;
import org.springframework.stereotype.Component;

/** In-memory identity provider for development and tests. Active only when the identity integration is in fake mode. */
@Component
@ConditionalOnIntegration(port = "identity", mode = "fake")
public class FakeIdentityProvider implements IdentityProvider, CredentialVerifier, IdentityUserLock, TokenVerifier {

    private static final Set<String> VALID_ROLES = Set.of("CLIENT", "PROVIDER", "ADMIN");

    private final Map<String, String> emailByUid = new ConcurrentHashMap<>();
    private final Map<String, String> passwordByUid = new ConcurrentHashMap<>();
    private final Set<String> verifiedUids = ConcurrentHashMap.newKeySet();
    private final Set<String> disabledUids = ConcurrentHashMap.newKeySet();
    private final Map<String, String> roleByUid = new ConcurrentHashMap<>();
    /** Access tokens issued by {@link #verify(String, String)}: token to uid. */
    private final Map<String, String> uidByToken = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong();
    private final FailureInjection failure = new FailureInjection();

    @Override
    public String createUser(String email, String password) {
        failure.throwIfArmed();
        String normalized = email.toLowerCase();
        synchronized (emailByUid) {
            if (emailByUid.containsValue(normalized)) {
                throw new ConflictException("Email already registered");
            }
            // Random, not a counter: the fake lives in memory, and a restarted instance must not reuse the UIDs
            // already stored in the accounts table (UNIQUE firebase_uid), as real Firebase never does.
            String uid = "fake-uid-" + java.util.UUID.randomUUID();
            emailByUid.put(uid, normalized);
            passwordByUid.put(uid, password);
            return uid;
        }
    }

    @Override
    public String verificationLink(String email) {
        failure.throwIfArmed();
        return "https://fake-identity.local/verify?token=" + sequence.incrementAndGet();
    }

    @Override
    public void assignRole(String uid, String role) {
        failure.throwIfArmed();
        if (role == null || !VALID_ROLES.contains(role)) {
            throw new IllegalArgumentException("Unknown role");
        }
        if (emailByUid.containsKey(uid)) {
            roleByUid.put(uid, role);
        }
    }

    @Override
    public void deleteUser(String uid) {
        failure.throwIfArmed();
        roleByUid.remove(uid);
        emailByUid.remove(uid);
        passwordByUid.remove(uid);
        uidByToken.values().removeIf(uid::equals);
        verifiedUids.remove(uid);
        disabledUids.remove(uid);
    }

    @Override
    public void disableUser(String uid) {
        failure.throwIfArmed();
        if (emailByUid.containsKey(uid)) {
            disabledUids.add(uid);
        }
    }

    @Override
    public void enableUser(String uid) {
        failure.throwIfArmed();
        disabledUids.remove(uid);
    }

    @Override
    public Optional<IdentitySession> verify(String email, String password) {
        failure.throwIfArmed();
        String normalized = email.toLowerCase();
        return emailByUid.entrySet().stream()
            .filter(user -> user.getValue().equals(normalized) && password.equals(passwordByUid.get(user.getKey())))
            .filter(user -> !disabledUids.contains(user.getKey()))
            .findFirst()
            .map(user -> {
                String idToken = "fake-id-token-" + sequence.incrementAndGet();
                uidByToken.put(idToken, user.getKey());
                return new IdentitySession(user.getKey(), idToken, "fake-refresh-token-" + sequence.incrementAndGet(),
                    3600, verifiedUids.contains(user.getKey()));
            });
    }

    /** A token issued by {@code verify} for a user that still exists; its role is the one assigned at that moment. */
    @Override
    public Optional<VerifiedToken> verify(String token) {
        failure.throwIfArmed();
        String uid = token == null ? null : uidByToken.get(token);
        if (uid == null || !emailByUid.containsKey(uid)) {
            return Optional.empty();
        }
        return Optional.of(new VerifiedToken(uid, roleByUid.get(uid)));
    }

    /** Stands for the user following the verification link (RF1.1), or the platform verifying its own account. */
    @Override
    public void markEmailVerified(String uid) {
        failure.throwIfArmed();
        if (emailByUid.containsKey(uid)) {
            verifiedUids.add(uid);
        }
    }

    /** The role put in the token of the user, or null if none was assigned. */
    public String roleOf(String uid) {
        return roleByUid.get(uid);
    }

    public java.util.Collection<String> assignedRoles() {
        return java.util.List.copyOf(roleByUid.values());
    }

    public boolean isDisabled(String uid) {
        return disabledUids.contains(uid);
    }

    public boolean contains(String uid) {
        return emailByUid.containsKey(uid);
    }

    public int size() {
        return emailByUid.size();
    }

    public void failNextCallWith(RuntimeException exception) {
        failure.failNextCallWith(exception);
    }
}
