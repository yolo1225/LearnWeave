CREATE TABLE learning_collection (
                                     id BIGINT NOT NULL AUTO_INCREMENT,
                                     collection_public_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
                                     owner_user_public_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
                                     name VARCHAR(100) NOT NULL,
                                     visibility VARCHAR(16) NOT NULL DEFAULT 'private',
                                     created_at DATETIME(6) NOT NULL,
                                     updated_at DATETIME(6) NOT NULL,
                                     PRIMARY KEY (id),
    -- UUID 仅作 API 标识，不作为随机聚簇主键。
                                     UNIQUE KEY uk_learning_collection_public_id (collection_public_id),
    -- 同一用户列表按创建时间和 ID 稳定倒序，避免时间相同导致顺序漂移。
                                     KEY idx_learning_collection_owner_created
                                         (owner_user_public_id, created_at DESC, id DESC),
                                     CONSTRAINT fk_learning_collection_owner
                                         FOREIGN KEY (owner_user_public_id)
                                             REFERENCES identity_user (public_id)
                                             ON DELETE RESTRICT,
                                     CONSTRAINT chk_learning_collection_visibility
                                         CHECK (visibility = 'private')
);