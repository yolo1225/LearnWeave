-- 给集合增加可审计的生命周期和乐观并发版本。
ALTER TABLE learning_collection
    ADD COLUMN row_version BIGINT UNSIGNED NOT NULL DEFAULT 1,
    ADD COLUMN state VARCHAR(16) NOT NULL DEFAULT 'active',
    ADD COLUMN deleted_at DATETIME(6) NULL,
    ADD CONSTRAINT chk_learning_collection_state
        CHECK (state IN ('active', 'deleted'));