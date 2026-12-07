package co.fixgo.access.repository;

import co.fixgo.access.model.Account;
import co.fixgo.access.model.DocumentType;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountRepository extends JpaRepository<Account, Long> {

    Optional<Account> findByEmail(String email);

    /** Locks the row until the transaction ends, so simultaneous failed logins are all counted (RF1.2). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Account a where a.id = :id")
    Optional<Account> findByIdForUpdate(@Param("id") Long id);

    Optional<Account> findByFirebaseUid(String firebaseUid);

    boolean existsByEmail(String email);

    boolean existsByUsername(String username);

    /** Document uniqueness is per role (RN-11). */
    boolean existsByRole_NameAndDocumentTypeAndDocumentNumber(
        String roleName, DocumentType documentType, String documentNumber);
}
