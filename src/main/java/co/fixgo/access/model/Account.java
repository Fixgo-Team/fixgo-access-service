package co.fixgo.access.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Platform account: identity data only. Profile data lives in client-service / provider-service. */
@Entity
@Table(name = "accounts")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "firebase_uid", nullable = false, updatable = false, length = 128)
    private String firebaseUid;

    @Column(nullable = false, length = 254)
    private String email;

    @Column(nullable = false, length = 50)
    private String username;

    @Enumerated(EnumType.STRING)
    @Column(name = "document_type", nullable = false, length = 10)
    private DocumentType documentType;

    @Column(name = "document_number", nullable = false, length = 30)
    private String documentNumber;

    @Column(name = "birth_date", nullable = false)
    private LocalDate birthDate;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "role_id", nullable = false, updatable = false)
    private Role role;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 25)
    private AccountStatus status;

    @Column(name = "failed_attempts", nullable = false)
    private int failedAttempts;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    /** The identity provider may have the user disabled by a lock and has to be re-enabled (RNF-18). */
    @Column(name = "provider_enable_pending", nullable = false)
    private boolean providerEnablePending;

    /** When the provider confirmed the disable of the current lock; null while it still has to be done. */
    @Column(name = "provider_disabled_at")
    private Instant providerDisabledAt;

    @Column(name = "suspension_reason", length = 500)
    private String suspensionReason;

    @Column(name = "data_consent_at", nullable = false, updatable = false)
    private Instant dataConsentAt;

    @Column(name = "data_policy_version", nullable = false, updatable = false, length = 20)
    private String dataPolicyVersion;

    @Column(nullable = false, length = 5)
    private Language language;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Theme theme;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Builder
    private Account(String firebaseUid, String email, String username, DocumentType documentType,
                    String documentNumber, LocalDate birthDate, Role role, Instant dataConsentAt,
                    String dataPolicyVersion) {
        this.firebaseUid = firebaseUid;
        this.email = email;
        this.username = username;
        this.documentType = documentType;
        this.documentNumber = documentNumber;
        this.birthDate = birthDate;
        this.role = role;
        this.dataConsentAt = dataConsentAt;
        this.dataPolicyVersion = dataPolicyVersion;
        this.status = AccountStatus.PENDING_VERIFICATION;
        this.language = Language.ES;
        this.theme = Theme.SYSTEM;
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public boolean isLocked(Instant now) {
        return lockedUntil != null && lockedUntil.isAfter(now);
    }

    /** Locked, or the lock expired but the identity provider has not been re-enabled yet (RNF-18). */
    public boolean isLoginBlocked(Instant now) {
        return isLocked(now) || providerEnablePending;
    }

    /**
     * Registers a failed login; locks the account once maxAttempts consecutive ones are reached (RF1.2). A failure
     * during a lock neither counts nor extends it, and an expired lock starts the count again.
     */
    public void registerFailedAttempt(int maxAttempts, Duration lockDuration, Instant now) {
        if (isLocked(now)) {
            return;
        }
        if (lockedUntil != null) {
            resetFailedAttempts();
        }
        failedAttempts++;
        if (failedAttempts >= maxAttempts) {
            lockedUntil = now.plus(lockDuration);
            providerEnablePending = true;
            providerDisabledAt = null;
        }
    }

    public void resetFailedAttempts() {
        failedAttempts = 0;
        lockedUntil = null;
    }

    public void confirmProviderDisabled(Instant now) {
        if (providerEnablePending) {
            providerDisabledAt = now;
        }
    }

    public void confirmProviderEnabled() {
        providerEnablePending = false;
        providerDisabledAt = null;
    }

    public void activate() {
        status = AccountStatus.ACTIVE;
    }

    public void deactivate() {
        status = AccountStatus.DEACTIVATED;
    }

    public void suspend(String reason) {
        status = AccountStatus.SUSPENDED;
        suspensionReason = reason;
    }

    /** Only the owner's own deactivation can be undone; an administrator suspension cannot (RF1.6). */
    public boolean canBeReactivatedByOwner() {
        return status == AccountStatus.DEACTIVATED;
    }

    public void changeLanguage(Language language) {
        this.language = language;
    }

    public void changeTheme(Theme theme) {
        this.theme = theme;
    }
}
