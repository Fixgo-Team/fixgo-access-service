package co.fixgo.access.repository;

import co.fixgo.access.model.LoginAttempt;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LoginAttemptRepository extends JpaRepository<LoginAttempt, Long> {

    /** Attempts from one IP since a given instant: source of the per-IP limit (RNF-18). */
    long countByIpAndCreatedAtAfter(String ip, Instant since);
}
