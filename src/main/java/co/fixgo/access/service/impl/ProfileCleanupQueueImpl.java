package co.fixgo.access.service.impl;

import co.fixgo.access.config.ProfileCleanupProperties;
import co.fixgo.access.model.PendingProfileCleanup;
import co.fixgo.access.repository.PendingProfileCleanupRepository;
import co.fixgo.access.service.ProfileCleanupQueue;
import java.time.Clock;
import java.time.Instant;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

@Service
public class ProfileCleanupQueueImpl implements ProfileCleanupQueue {

    private final PendingProfileCleanupRepository repository;
    private final ProfileCleanupProperties properties;
    private final Clock clock;

    public ProfileCleanupQueueImpl(PendingProfileCleanupRepository repository, ProfileCleanupProperties properties,
                                   Clock clock) {
        this.repository = repository;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public void enqueue(long accountId) {
        if (repository.existsByAccountId(accountId)) {
            return;
        }
        Instant now = clock.instant();
        try {
            repository.save(new PendingProfileCleanup(accountId, now, now.plus(properties.baseBackoff())));
        } catch (DataIntegrityViolationException e) {
            // Queued at the same moment by another thread: the unique key on account_id already holds it.
        }
    }
}
