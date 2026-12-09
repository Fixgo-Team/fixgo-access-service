package co.fixgo.access.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** One login attempt counted against the per-IP limit (RNF-18). Immutable. */
@Entity
@Table(name = "login_ip_hits")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LoginIpHit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false, length = 45)
    private String ip;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public LoginIpHit(String ip, Instant createdAt) {
        this.ip = ip;
        this.createdAt = createdAt;
    }
}
