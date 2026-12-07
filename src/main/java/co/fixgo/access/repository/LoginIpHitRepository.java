package co.fixgo.access.repository;

import co.fixgo.access.model.LoginIpHit;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface LoginIpHitRepository extends JpaRepository<LoginIpHit, Long> {

    long countByIpAndCreatedAtAfter(String ip, Instant since);

    @Transactional
    @Modifying
    @Query("delete from LoginIpHit h where h.ip = :ip and h.createdAt <= :limit")
    int purge(@Param("ip") String ip, @Param("limit") Instant limit);
}
