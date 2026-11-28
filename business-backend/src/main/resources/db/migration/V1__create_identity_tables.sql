CREATE TABLE identity_user (
                               id BIGINT NOT NULL AUTO_INCREMENT,
                               public_id VARCHAR(64)
                                      CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
                               username VARCHAR(32)
                                      CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
                               password_hash VARCHAR(255) NOT NULL,
                               display_name VARCHAR(128) NOT NULL,
                               role VARCHAR(16) NOT NULL DEFAULT 'user',
                               status VARCHAR(16) NOT NULL DEFAULT 'active',
                               auth_version BIGINT NOT NULL DEFAULT 0,
                               version BIGINT NOT NULL DEFAULT 0,
                               password_changed_at DATETIME(6) NOT NULL,
                               created_at DATETIME(6) NOT NULL,
                               updated_at DATETIME(6) NOT NULL,
                               PRIMARY KEY (id),
                               UNIQUE KEY uk_identity_user_public_id (public_id),
                               UNIQUE KEY uk_identity_user_username (username),
                               KEY idx_identity_user_role_status (role, status, id),
                               CONSTRAINT chk_identity_user_role
                                   CHECK (role IN ('user', 'admin')),
                               CONSTRAINT chk_identity_user_status
                                   CHECK (status IN ('active', 'disabled', 'closing', 'closed'))
);

CREATE TABLE identity_learner_link (
                                       user_id BIGINT NOT NULL,
                                       learner_public_id VARCHAR(64)
                                                   CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
                                       PRIMARY KEY (user_id),
                                       UNIQUE KEY uk_identity_learner_public_id (learner_public_id),
                                       CONSTRAINT fk_identity_learner_user
                                           FOREIGN KEY (user_id) REFERENCES identity_user(id)
);
