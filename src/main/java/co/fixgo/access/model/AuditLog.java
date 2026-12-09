package co.fixgo.access.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Insert-only audit record (BD-06, RNF-21). Immutable. */
@Entity
@Table(name = "audit_log")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", updatable = false)
    private Long userId;

    @Column(nullable = false, updatable = false, length = 100)
    private String action;

    @Column(nullable = false, updatable = false, length = 50)
    private String module;

    @Column(nullable = false, updatable = false, length = 20)
    private String result;

    @Column(updatable = false, length = 45)
    private String ip;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public AuditLog(Long userId, String action, String module, String result, String ip) {
        this.userId = userId;
        this.action = action;
        this.module = module;
        this.result = result;
        this.ip = ip;
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }
}
