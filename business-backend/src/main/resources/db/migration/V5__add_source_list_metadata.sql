-- 增量补齐摘要列表元数据，不重写 V1/V2 或已存在来源/解析记录。
ALTER TABLE content_sources
    ADD COLUMN created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6);

ALTER TABLE content_collection_sources
    ADD COLUMN link_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    ADD COLUMN created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    ADD COLUMN link_version BIGINT UNSIGNED NOT NULL DEFAULT 1;

-- 历史关联没有公开 ID，逐条补齐；历史时间为本次迁移时间，不伪造原关联时间。
UPDATE content_collection_sources SET link_id = UUID() WHERE link_id IS NULL;

ALTER TABLE content_collection_sources
    MODIFY COLUMN link_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    ADD UNIQUE KEY uk_collection_source_link_public (link_id),
    ADD KEY idx_collection_source_page (collection_id, created_at DESC, link_id DESC);
