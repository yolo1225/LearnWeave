-- 索引元数据独立于解析正文；保留任务墓碑以便跨存储恢复。
CREATE TABLE content_index_requests (
    revision_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    source_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    version_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    owner VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    epoch BIGINT UNSIGNED NOT NULL,
    blocked_reason VARCHAR(64) NULL,
    next_check_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    fulfilled BOOLEAN NOT NULL DEFAULT FALSE,
    INDEX (fulfilled,next_check_at)
) ENGINE=InnoDB;
CREATE TABLE content_index_builds (
    public_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    source_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    version_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    revision_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    owner VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    epoch BIGINT UNSIGNED NOT NULL,
    profile CHAR(64) NOT NULL,
    generation INT UNSIGNED NOT NULL,
    state VARCHAR(16) NOT NULL DEFAULT 'queued',
    attempt INT UNSIGNED NOT NULL DEFAULT 1,
    lease_token CHAR(36) NOT NULL,
    lease_until DATETIME(6) NOT NULL,
    deadline DATETIME(6) NOT NULL,
    input_hash CHAR(64) NOT NULL,
    task_id CHAR(36) NULL,
    manifest LONGTEXT NULL,
    manifest_hash CHAR(64) NULL,
    chunk_count INT UNSIGNED NOT NULL DEFAULT 0,
    failure_code VARCHAR(64) NULL,
    retry_of CHAR(36) NULL,
    cleanup_id CHAR(36) NULL,
    cleaned BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    updated_at DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    UNIQUE(version_id,generation),
    INDEX(state,updated_at), INDEX(source_id,cleaned),
    CHECK(state IN ('queued','building','ready','failed','revoked'))
) ENGINE=InnoDB;
CREATE TABLE content_index_heads (
    version_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    build_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    row_version BIGINT UNSIGNED NOT NULL DEFAULT 1,
    FOREIGN KEY(build_id) REFERENCES content_index_builds(public_id)
) ENGINE=InnoDB;
CREATE TABLE content_index_commands (
    owner VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_key VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_hash CHAR(64) NOT NULL,
    build_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY(owner,request_key),
    FOREIGN KEY(build_id) REFERENCES content_index_builds(public_id)
) ENGINE=InnoDB;

-- 全局任务槽受理锁，跨账号并发不能突破上限。
CREATE TABLE content_index_queue_lock (id TINYINT PRIMARY KEY CHECK(id=1)) ENGINE=InnoDB;
INSERT INTO content_index_queue_lock(id) VALUES(1);
