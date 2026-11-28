CREATE TABLE content_storage_usage (
                                       id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
                                       owner VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
                                       used_bytes BIGINT UNSIGNED NOT NULL DEFAULT 0,
                                       reserved_bytes BIGINT UNSIGNED NOT NULL DEFAULT 0,
                                       row_version BIGINT UNSIGNED NOT NULL DEFAULT 1,
                                       created_at DATETIME(6) NOT NULL,
                                       updated_at DATETIME(6) NOT NULL,
                                       UNIQUE KEY uk_content_usage_owner (owner),
                                       FOREIGN KEY (owner) REFERENCES identity_user(public_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 为集合外键提供同一账号范围内的引用目标。
ALTER TABLE learning_collection
    ADD UNIQUE KEY uk_collection_owner_public (owner_user_public_id, collection_public_id);

CREATE TABLE content_file_uploads (
                                      id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
                                      upload_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
                                      owner VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
                                      collection_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
                                      storage_key VARCHAR(255) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
                                      original_name VARCHAR(200) NOT NULL,
                                      request_key_hash BINARY(32) NOT NULL,
                                      declared_size BIGINT UNSIGNED NOT NULL CHECK (declared_size > 0),
                                      reserved_bytes BIGINT UNSIGNED NOT NULL,
                                      byte_size BIGINT UNSIGNED,
                                      raw_sha256 BINARY(32),
                                      expires_at DATETIME(6) NOT NULL,
                                      confirm_by DATETIME(6) NOT NULL,
                                      state VARCHAR(16) NOT NULL DEFAULT 'receiving',
                                      lease_token CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
                                      lease_until DATETIME(6),
                                      io_deadline DATETIME(6),
                                      published_http_status SMALLINT UNSIGNED,
                                      published_response JSON,
                                      next_cleanup_at DATETIME(6),
                                      cleanup_attempt INT UNSIGNED NOT NULL DEFAULT 0,
                                      failure_code VARCHAR(64),
                                      last_checked_at DATETIME(6),
                                      created_at DATETIME(6) NOT NULL,
                                      updated_at DATETIME(6) NOT NULL,
                                      UNIQUE KEY uk_source_upload_public (upload_id),
                                      UNIQUE KEY uk_source_upload_owner_public (owner, upload_id),
                                      UNIQUE KEY uk_source_upload_key (storage_key),
                                      UNIQUE KEY uk_source_upload_request (owner, collection_id, request_key_hash),
                                      KEY idx_source_upload_cleanup (state, next_cleanup_at, id),
                                      FOREIGN KEY (owner, collection_id)
                                          REFERENCES learning_collection(owner_user_public_id, collection_public_id),
                                      CHECK (state IN ('receiving','sealed','committed','cleaning','cleaned'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;