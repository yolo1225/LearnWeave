-- Object identity is independent of the declared media type.
CREATE TABLE content_source_objects (
                                        id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
                                        upload_id BIGINT UNSIGNED NOT NULL UNIQUE,
                                        owner VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
                                        digest BINARY(32) NOT NULL,
                                        byte_size BIGINT UNSIGNED NOT NULL,
                                        UNIQUE (owner,digest),
                                        FOREIGN KEY (upload_id) REFERENCES content_file_uploads(id)
) ENGINE=InnoDB;
CREATE TABLE content_sources (
                                 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
                                 public_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
                                 owner VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
                                 title VARCHAR(200) NOT NULL,
                                 FOREIGN KEY (owner) REFERENCES identity_user(public_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE content_source_versions (
                                         id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
                                         public_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
                                         source_id BIGINT UNSIGNED NOT NULL,
                                         object_id BIGINT UNSIGNED NOT NULL,
                                         media_type VARCHAR(80) NOT NULL,
                                         format VARCHAR(24) NOT NULL,
                                         version_number INT UNSIGNED NOT NULL DEFAULT 1,
                                         active_revision_id BIGINT UNSIGNED,
                                         UNIQUE (source_id,version_number),
                                         UNIQUE (id,source_id),
                                         FOREIGN KEY (source_id) REFERENCES content_sources(id),
                                         FOREIGN KEY (object_id) REFERENCES content_source_objects(id)
) ENGINE=InnoDB;
CREATE TABLE content_source_admissions (
                                           id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
                                           object_id BIGINT UNSIGNED NOT NULL,
                                           media_type VARCHAR(80) NOT NULL,
                                           version_id BIGINT UNSIGNED NOT NULL UNIQUE,
                                           UNIQUE (object_id,media_type),
                                           FOREIGN KEY (object_id) REFERENCES content_source_objects(id),
                                           FOREIGN KEY (version_id) REFERENCES content_source_versions(id)
) ENGINE=InnoDB;
CREATE TABLE content_collection_sources (
                                            id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
                                            collection_id BIGINT NOT NULL,
                                            source_id BIGINT UNSIGNED NOT NULL,
                                            version_id BIGINT UNSIGNED NOT NULL,
                                            UNIQUE (collection_id,source_id),
                                            FOREIGN KEY (collection_id) REFERENCES learning_collection(id),
                                            FOREIGN KEY (version_id,source_id) REFERENCES content_source_versions(id,source_id)
) ENGINE=InnoDB;
CREATE TABLE content_processing_jobs (
                                         id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
                                         public_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
                                         version_id BIGINT UNSIGNED NOT NULL,
                                         retry_of BIGINT UNSIGNED UNIQUE,
                                         state VARCHAR(16) NOT NULL DEFAULT 'queued',
                                         attempt INT UNSIGNED NOT NULL DEFAULT 0,
                                         processor_version VARCHAR(64) NOT NULL,
                                         config_hash CHAR(64) NOT NULL,
                                         lease_token CHAR(36),
                                         lease_until DATETIME(6),
                                         failure_code VARCHAR(64),
                                         retryable BOOLEAN NOT NULL DEFAULT FALSE,
                                         updated_at DATETIME(6) NOT NULL,
                                         INDEX (state,id),
                                         INDEX (state,lease_until),
                                         FOREIGN KEY (version_id) REFERENCES content_source_versions(id),
                                         FOREIGN KEY (retry_of) REFERENCES content_processing_jobs(id)
) ENGINE=InnoDB;
CREATE TABLE content_parsing_revisions (
                                           id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
                                           public_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
                                           version_id BIGINT UNSIGNED NOT NULL,
                                           job_id BIGINT UNSIGNED NOT NULL UNIQUE,
                                           UNIQUE (version_id,id),
                                           FOREIGN KEY (version_id) REFERENCES content_source_versions(id),
                                           FOREIGN KEY (job_id) REFERENCES content_processing_jobs(id)
) ENGINE=InnoDB;
ALTER TABLE content_source_versions ADD FOREIGN KEY (id,active_revision_id)
    REFERENCES content_parsing_revisions(version_id,id);
CREATE TABLE content_parsing_blocks (
                                        id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
                                        revision_id BIGINT UNSIGNED NOT NULL,
                                        block_id VARCHAR(64) NOT NULL,
                                        ordinal INT UNSIGNED NOT NULL,
                                        start_code_point INT UNSIGNED NOT NULL,
                                        end_code_point INT UNSIGNED NOT NULL,
                                        body TEXT NOT NULL,
                                        UNIQUE (revision_id,ordinal),
                                        UNIQUE (revision_id,block_id),
                                        FOREIGN KEY (revision_id) REFERENCES content_parsing_revisions(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;