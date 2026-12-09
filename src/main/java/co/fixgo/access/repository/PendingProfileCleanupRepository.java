package co.fixgo.access.repository;

import co.fixgo.access.model.CleanupStatus;
import co.fixgo.access.model.PendingProfileCleanup;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PendingProfileCleanupRepository extends JpaRepository<PendingProfileCleanup, Long> {

    boolean existsByAccountId(Long accountId);

    List<PendingProfileCleanup> findTop50ByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAtAsc(
        CleanupStatus status, Instant now);
}
