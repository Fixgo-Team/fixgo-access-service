-- V1: base account schema for fixgo_access (SRS 2.1, RF1.1-RF1.3, RF1.2, BD-01..BD-06).
-- All timestamps are UTC (BD-02).

CREATE TABLE roles (
    id   BIGINT      NOT NULL AUTO_INCREMENT,
    name VARCHAR(20) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_roles_name UNIQUE (name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

INSERT INTO roles (name) VALUES ('CLIENT'), ('PROVIDER'), ('ADMIN');

CREATE TABLE accounts (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    firebase_uid        VARCHAR(128) NOT NULL,
    email               VARCHAR(254) NOT NULL,
    username            VARCHAR(50)  NOT NULL,
    document_type       VARCHAR(10)  NOT NULL,
    document_number     VARCHAR(30)  NOT NULL,
    birth_date          DATE         NOT NULL,
    role_id             BIGINT       NOT NULL,
    status              VARCHAR(25)  NOT NULL DEFAULT 'PENDING_VERIFICATION',
    failed_attempts     INT          NOT NULL DEFAULT 0,
    locked_until        DATETIME(6)  NULL,
    suspension_reason   VARCHAR(500) NULL,
    data_consent_at     DATETIME(6)  NOT NULL,
    data_policy_version VARCHAR(20)  NOT NULL,
    language            VARCHAR(5)   NOT NULL DEFAULT 'es',
    theme               VARCHAR(10)  NOT NULL DEFAULT 'SYSTEM',
    created_at          DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at          DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT uq_accounts_firebase_uid UNIQUE (firebase_uid),
    CONSTRAINT uq_accounts_email UNIQUE (email),
    CONSTRAINT uq_accounts_username UNIQUE (username),
    CONSTRAINT uq_accounts_document_role UNIQUE (role_id, document_type, document_number),
    CONSTRAINT fk_accounts_role FOREIGN KEY (role_id) REFERENCES roles (id) ON DELETE RESTRICT,
    CONSTRAINT ck_accounts_document_type CHECK (document_type IN ('CC', 'CE', 'PASSPORT')),
    CONSTRAINT ck_accounts_status CHECK (status IN
        ('PENDING_VERIFICATION', 'ACTIVE', 'DEACTIVATED', 'SUSPENDED', 'ANONYMIZED')),
    CONSTRAINT ck_accounts_theme CHECK (theme IN ('LIGHT', 'DARK', 'SYSTEM')),
    CONSTRAINT ck_accounts_language CHECK (language IN ('es', 'en')),
    CONSTRAINT ck_accounts_failed_attempts CHECK (failed_attempts >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- Every login attempt (RF1.2). Also the source of the per-IP counter (RNF-18); kept at least 90 days.
CREATE TABLE login_attempts (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    account_id BIGINT       NULL,
    email      VARCHAR(254) NOT NULL,
    ip         VARCHAR(45)  NOT NULL,
    user_agent VARCHAR(500) NULL,
    success    BOOLEAN      NOT NULL,
    created_at DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    KEY idx_login_attempts_ip_created (ip, created_at),
    KEY idx_login_attempts_account_created (account_id, created_at),
    CONSTRAINT fk_login_attempts_account FOREIGN KEY (account_id) REFERENCES accounts (id) ON DELETE RESTRICT
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- Audit log (BD-06, RNF-21): insert-only. Same structure in every service.
CREATE TABLE audit_log (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    user_id    BIGINT       NULL,
    action     VARCHAR(100) NOT NULL,
    module     VARCHAR(50)  NOT NULL,
    result     VARCHAR(20)  NOT NULL,
    ip         VARCHAR(45)  NULL,
    created_at DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    KEY idx_audit_log_created (created_at),
    KEY idx_audit_log_user_created (user_id, created_at),
    KEY idx_audit_log_module_action (module, action)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TRIGGER trg_audit_log_no_update BEFORE UPDATE ON audit_log
FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'audit_log is insert-only';

CREATE TRIGGER trg_audit_log_no_delete BEFORE DELETE ON audit_log
FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'audit_log is insert-only';
