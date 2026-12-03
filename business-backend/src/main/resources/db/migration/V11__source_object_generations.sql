-- Keep immutable content digests searchable while allowing a fresh upload generation
-- to coexist with an older object that is being physically deleted.
SET @lw_digest_unique_index = (
    SELECT index_name
    FROM (
        SELECT index_name,
               GROUP_CONCAT(column_name ORDER BY seq_in_index SEPARATOR ',') AS indexed_columns,
               MAX(non_unique) AS non_unique
        FROM information_schema.statistics
        WHERE table_schema = DATABASE() AND table_name = 'content_source_objects'
        GROUP BY index_name
    ) AS object_indexes
    WHERE indexed_columns = 'owner,digest' AND non_unique = 0
    LIMIT 1
);
SET @lw_drop_digest_unique_sql = IF(
    @lw_digest_unique_index IS NULL,
    'SELECT 1',
    CONCAT('ALTER TABLE content_source_objects DROP INDEX `', @lw_digest_unique_index, '`')
);
PREPARE lw_drop_digest_unique_stmt FROM @lw_drop_digest_unique_sql;
EXECUTE lw_drop_digest_unique_stmt;
DEALLOCATE PREPARE lw_drop_digest_unique_stmt;

CREATE INDEX idx_source_object_owner_digest
    ON content_source_objects(owner, digest, id);
