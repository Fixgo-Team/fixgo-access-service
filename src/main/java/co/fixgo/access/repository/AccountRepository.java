package co.fixgo.access.repository;

import co.fixgo.access.model.Account;
import co.fixgo.access.model.DocumentType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AccountRepository extends JpaRepository<Account, Long> {

    Optional<Account> findByEmail(String email);

    Optional<Account> findByFirebaseUid(String firebaseUid);

    boolean existsByEmail(String email);

    boolean existsByUsername(String username);

    /** Document uniqueness is per role (RN-11). */
    boolean existsByRole_NameAndDocumentTypeAndDocumentNumber(
        String roleName, DocumentType documentType, String documentNumber);
}
