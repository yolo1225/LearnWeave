CREATE TABLE identity_admin_guard (
    id TINYINT UNSIGNED NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT chk_identity_admin_guard_singleton CHECK (id = 1)
) ENGINE=InnoDB;

INSERT INTO identity_admin_guard (id) VALUES (1);

CREATE TABLE identity_security_event (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    event_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    actor_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    target_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    action VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    result VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_identity_security_event_id (event_id),
    KEY idx_identity_security_event_target_created (target_id, created_at, id),
    CONSTRAINT fk_identity_security_event_actor FOREIGN KEY (actor_id) REFERENCES identity_user(public_id),
    CONSTRAINT fk_identity_security_event_target FOREIGN KEY (target_id) REFERENCES identity_user(public_id),
    CONSTRAINT chk_identity_security_event_result CHECK (result IN ('succeeded'))
) ENGINE=InnoDB;

