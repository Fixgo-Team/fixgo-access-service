package co.fixgo.access.repository;

import co.fixgo.access.model.AuditLog;
import java.util.List;
import org.springframework.data.repository.Repository;

/** Deliberately not a JpaRepository: audit records can only be inserted and read (RNF-21). */
public interface AuditLogRepository extends Repository<AuditLog, Long> {

    AuditLog save(AuditLog entry);

    List<AuditLog> findByModuleAndAction(String module, String action);
}
