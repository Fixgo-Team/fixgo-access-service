-- V2: durable queue of client profiles that a failed registration may have left in client-service, and the
-- ShedLock table that keeps scheduled jobs on one instance at a time (RNF-29, V14).
-- No foreign key on account_id: the account row of a failed registration is deleted. Ids and instants only (UTC).
CREATE TABLE pending_profile_cleanups (
    id              BIGINT      NOT NULL AUTO_INCREMENT,
    account_id      BIGINT      NOT NULL,
    status          VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    attempts        INT         NOT NULL DEFAULT 0,
    next_attempt_at DATETIME(6) NOT NULL,
    created_at      DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at      DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT uq_pending_profile_cleanups_account UNIQUE (account_id),
    CONSTRAINT ck_pending_profile_cleanups_status CHECK (status IN ('PENDING', 'DONE', 'NEEDS_REVIEW')),
    CONSTRAINT ck_pending_profile_cleanups_attempts CHECK (attempts >= 0),
    KEY idx_pending_profile_cleanups_due (status, next_attempt_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE shedlock (
    name       VARCHAR(64)  NOT NULL,
    lock_until TIMESTAMP(3) NOT NULL,
    locked_at  TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    locked_by  VARCHAR(255) NOT NULL,
    PRIMARY KEY (name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;
