package co.fixgo.access.repository;

import co.fixgo.access.model.LoginIpHit;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface LoginIpHitRepository extends JpaRepository<LoginIpHit, Long> {

    long countByIpAndCreatedAtAfter(String ip, Instant since);

    @Query("select h.id from LoginIpHit h where h.ip = :ip and h.createdAt <= :limit")
    List<Long> findIdsNotAfter(@Param("ip") String ip, @Param("limit") Instant limit);

    @Transactional
    @Modifying
    @Query("delete from LoginIpHit h where h.id = :id")
    int deleteIfPresent(@Param("id") Long id);

    /**
     * Removes the attempts of the IP made up to the limit, one by primary key at a time. A single delete over
     * (ip, created_at) locks that index before the row, the reverse of a delete by id, and also locks the first
     * attempt past the limit: simultaneous logins from one IP deadlocked. Do not call it inside a transaction.
     */
    default void purge(String ip, Instant limit) {
        findIdsNotAfter(ip, limit).forEach(this::deleteIfPresent);
    }
}
