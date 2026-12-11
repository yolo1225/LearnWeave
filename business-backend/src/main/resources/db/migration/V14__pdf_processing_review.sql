ALTER TABLE content_processing_jobs
    ADD COLUMN result_token_hash BINARY(32) NULL AFTER lease_until,
    ADD COLUMN parsing_config_version BIGINT UNSIGNED NOT NULL DEFAULT 0 AFTER config_hash;

ALTER TABLE content_parsing_blocks
    ADD COLUMN kind VARCHAR(16) NOT NULL DEFAULT 'text' AFTER block_id,
    ADD COLUMN locator_json JSON NULL AFTER end_code_point,
    ADD COLUMN payload_json JSON NULL AFTER locator_json;

ALTER TABLE content_storage_usage
    ADD COLUMN used_artifact_bytes BIGINT UNSIGNED NOT NULL DEFAULT 0 AFTER used_bytes,
    ADD COLUMN reserved_artifact_bytes BIGINT UNSIGNED NOT NULL DEFAULT 0 AFTER reserved_bytes;

ALTER TABLE content_file_uploads
    ADD COLUMN external_processing_consent BOOLEAN NOT NULL DEFAULT FALSE AFTER config_version,
    ADD COLUMN external_processing_consent_at DATETIME(6) NULL AFTER external_processing_consent,
    ADD COLUMN external_processing_policy_version VARCHAR(64) NULL AFTER external_processing_consent_at;

CREATE TABLE content_pdf_review_candidates (
    job_id BIGINT UNSIGNED PRIMARY KEY,
    attempt INT UNSIGNED NOT NULL,
    input_hash BINARY(32) NOT NULL,
    config_hash CHAR(64) NOT NULL,
    config_version BIGINT UNSIGNED NOT NULL,
    candidate_json JSON NOT NULL,
    candidate_hash BINARY(32) NOT NULL,
    review_version BIGINT UNSIGNED NOT NULL DEFAULT 1,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    UNIQUE KEY uk_pdf_review_attempt (job_id, attempt),
    FOREIGN KEY (job_id) REFERENCES content_processing_jobs(id)
) ENGINE=InnoDB;

CREATE TABLE content_pdf_review_pages (
    job_id BIGINT UNSIGNED NOT NULL,
    page_number INT UNSIGNED NOT NULL,
    review_status VARCHAR(16) NOT NULL DEFAULT 'pending',
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY(job_id, page_number),
    FOREIGN KEY (job_id) REFERENCES content_processing_jobs(id),
    CHECK(review_status IN ('pending','confirmed','skipped'))
) ENGINE=InnoDB;

CREATE TABLE content_pdf_review_artifacts (
    job_id BIGINT UNSIGNED NOT NULL,
    artifact_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    page_number INT UNSIGNED NOT NULL,
    media_type VARCHAR(32) NOT NULL,
    byte_size BIGINT UNSIGNED NOT NULL,
    width INT UNSIGNED NOT NULL,
    height INT UNSIGNED NOT NULL,
    sha256 BINARY(32) NOT NULL,
    state VARCHAR(16) NOT NULL DEFAULT 'receiving',
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY(job_id,artifact_id),
    FOREIGN KEY (job_id) REFERENCES content_processing_jobs(id),
    CHECK(state IN ('receiving','available','deleting','deleted'))
) ENGINE=InnoDB;

CREATE TABLE content_revision_artifacts (
    revision_id BIGINT UNSIGNED NOT NULL,
    block_id VARCHAR(64) NOT NULL,
    artifact_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    purpose VARCHAR(24) NOT NULL,
    PRIMARY KEY(revision_id,block_id,artifact_id,purpose),
    FOREIGN KEY(revision_id,block_id) REFERENCES content_parsing_blocks(revision_id,block_id),
    CHECK(purpose IN ('image','table_preview'))
-- Match V4's explicit utf8mb4 default rather than inheriting the database collation.
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
