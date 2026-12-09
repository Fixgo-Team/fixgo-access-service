package co.fixgo.access.client.fake;

import co.fixgo.access.client.ClientProfileGateway;
import co.fixgo.access.exception.ConflictException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import co.fixgo.access.config.ConditionalOnIntegration;
import org.springframework.stereotype.Component;

/** In-memory client-service for development and tests. Active only when the client-service integration is in fake mode. */
@Component
@ConditionalOnIntegration(port = "client-service", mode = "fake")
public class FakeClientProfileGateway implements ClientProfileGateway {

    private final Map<Long, NewClientProfile> profiles = new ConcurrentHashMap<>();
    private final FailureInjection failure = new FailureInjection();

    @Override
    public void createProfile(NewClientProfile profile) {
        failure.throwIfArmed();
        if (profiles.putIfAbsent(profile.accountId(), profile) != null) {
            throw new ConflictException("The account already has a client profile");
        }
    }

    @Override
    public DeleteResult deleteProfile(long accountId) {
        failure.throwIfArmed();
        return profiles.remove(accountId) != null ? DeleteResult.DELETED : DeleteResult.NOT_FOUND;
    }

    public boolean contains(long accountId) {
        return profiles.containsKey(accountId);
    }

    public int size() {
        return profiles.size();
    }

    public void failNextCallWith(RuntimeException exception) {
        failure.failNextCallWith(exception);
    }
}
