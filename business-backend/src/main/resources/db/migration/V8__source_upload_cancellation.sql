ALTER TABLE content_file_uploads
    ADD COLUMN cancelled BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN cleanup_state VARCHAR(16) NOT NULL DEFAULT 'none',
    ADD CONSTRAINT chk_source_upload_cleanup_state
        CHECK (cleanup_state IN ('none', 'pending', 'running', 'blocked', 'succeeded'));

CREATE INDEX idx_source_upload_cancel_cleanup
    ON content_file_uploads (cancelled, cleanup_state, next_cleanup_at, id);
