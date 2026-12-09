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

/** One login attempt (RF1.2, RNF-18). Immutable. */
@Entity
@Table(name = "login_attempts")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LoginAttempt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", updatable = false)
    private Long accountId;

    @Column(nullable = false, updatable = false, length = 254)
    private String email;

    @Column(nullable = false, updatable = false, length = 45)
    private String ip;

    @Column(name = "user_agent", updatable = false, length = 500)
    private String userAgent;

    @Column(nullable = false, updatable = false)
    private boolean success;

    @Column(name = "remember_me", nullable = false, updatable = false)
    private boolean rememberMe;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public LoginAttempt(Long accountId, String email, String ip, String userAgent, boolean success,
                        boolean rememberMe) {
        this.accountId = accountId;
        this.email = email;
        this.ip = ip;
        this.userAgent = userAgent;
        this.success = success;
        this.rememberMe = rememberMe;
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }
}
