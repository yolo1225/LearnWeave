-- Fail on incompatible historical data; never merge or discard existing snapshots.
ALTER TABLE content_source_versions
    ADD CONSTRAINT chk_single_source_snapshot CHECK (version_number = 1),
    ADD UNIQUE KEY uk_single_source_snapshot (source_id);
ALTER TABLE content_sources
    ADD lifecycle VARCHAR(16) NOT NULL DEFAULT 'active',
    ADD epoch BIGINT UNSIGNED NOT NULL DEFAULT 1,
    ADD CONSTRAINT chk_source_lifecycle CHECK (lifecycle IN ('active','deleting','deleted'));
ALTER TABLE content_source_objects ADD deleting BOOLEAN NOT NULL DEFAULT FALSE;

-- Durable tombstone survives payload cleanup. Internal object IDs are not public API fields.
CREATE TABLE content_source_deletions (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    public_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
    source_id BIGINT UNSIGNED NOT NULL UNIQUE,
    state VARCHAR(16) NOT NULL DEFAULT 'queued',
    stage VARCHAR(16) NOT NULL DEFAULT 'database',
    object_id BIGINT UNSIGNED NULL,
    upload_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    byte_size BIGINT UNSIGNED NULL,
    attempt INT UNSIGNED NOT NULL DEFAULT 0,
    lease_token CHAR(36) NULL,
    lease_until DATETIME(6) NULL,
    next_attempt_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    failure_code VARCHAR(64) NULL,
    requested_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    FOREIGN KEY (source_id) REFERENCES content_sources(id),
    CHECK (state IN ('queued','running','blocked','succeeded')),
    CHECK (stage IN ('database','original','done')),
    INDEX idx_deletion_due(state,next_attempt_at,lease_until)
) ENGINE=InnoDB;
