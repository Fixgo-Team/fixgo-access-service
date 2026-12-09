-- V3: counter of the per-IP login limit (RNF-18), shared by all instances. One row per attempt that was let
-- through; rows older than the window are purged. It is a technical counter, not the attempt history, which is
-- login_attempts (kept at least 90 days). All timestamps are UTC (BD-02).
CREATE TABLE login_ip_hits (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    ip         VARCHAR(45) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_login_ip_hits_ip_created (ip, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;
