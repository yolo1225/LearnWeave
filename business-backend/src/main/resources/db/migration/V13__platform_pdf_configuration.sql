CREATE TABLE platform_config_revisions (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    public_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
    version BIGINT UNSIGNED NOT NULL UNIQUE,
    config_json JSON NOT NULL,
    created_by VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at DATETIME(6) NOT NULL,
    UNIQUE KEY uk_platform_config_revision (id, version),
    FOREIGN KEY (created_by) REFERENCES identity_user(public_id)
) ENGINE=InnoDB;

ALTER TABLE content_file_uploads
    ADD COLUMN config_version BIGINT UNSIGNED NOT NULL DEFAULT 0 AFTER declared_size;

CREATE TABLE platform_config_head (
    id TINYINT UNSIGNED PRIMARY KEY,
    revision_id BIGINT UNSIGNED NULL,
    version BIGINT UNSIGNED NOT NULL,
    FOREIGN KEY (revision_id, version) REFERENCES platform_config_revisions(id, version),
    CHECK (id = 1)
) ENGINE=InnoDB;
INSERT INTO platform_config_head(id,revision_id,version) VALUES(1,NULL,0);

CREATE TABLE platform_config_secrets (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    revision_id BIGINT UNSIGNED NOT NULL,
    secret_name VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    nonce BINARY(12) NOT NULL,
    ciphertext VARBINARY(4096) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    UNIQUE KEY uk_platform_secret_revision_name (revision_id, secret_name),
    FOREIGN KEY (revision_id) REFERENCES platform_config_revisions(id)
) ENGINE=InnoDB;

CREATE TABLE platform_config_audit (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    revision_id BIGINT UNSIGNED NOT NULL,
    actor_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    changed_keys JSON NOT NULL,
    secret_action VARCHAR(16) NOT NULL DEFAULT 'unchanged',
    reason VARCHAR(500) NOT NULL DEFAULT '',
    created_at DATETIME(6) NOT NULL,
    FOREIGN KEY (revision_id) REFERENCES platform_config_revisions(id),
    FOREIGN KEY (actor_id) REFERENCES identity_user(public_id)
) ENGINE=InnoDB;

