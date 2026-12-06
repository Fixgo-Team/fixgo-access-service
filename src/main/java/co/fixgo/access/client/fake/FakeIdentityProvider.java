package co.fixgo.access.client.fake;

import co.fixgo.access.client.IdentityProvider;
import co.fixgo.access.exception.ConflictException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** In-memory identity provider for development and tests. Active only with fixgo.integrations.mode=fake. */
@Component
@ConditionalOnProperty(prefix = "fixgo.integrations", name = "mode", havingValue = "fake")
public class FakeIdentityProvider implements IdentityProvider {

    private final Map<String, String> emailByUid = new ConcurrentHashMap<>();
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
            String uid = "fake-uid-" + sequence.incrementAndGet();
            emailByUid.put(uid, normalized);
            return uid;
        }
    }

    @Override
    public String verificationLink(String email) {
        failure.throwIfArmed();
        return "https://fake-identity.local/verify?token=" + sequence.incrementAndGet();
    }

    @Override
    public void deleteUser(String uid) {
        failure.throwIfArmed();
        emailByUid.remove(uid);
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
