UPDATE content_index_requests q
JOIN content_sources s ON s.public_id = q.source_id AND s.epoch = q.epoch
JOIN content_source_versions v ON v.public_id = q.version_id AND v.source_id = s.id
JOIN content_parsing_revisions r ON r.id = v.active_revision_id AND r.public_id = q.revision_id
SET q.fulfilled = FALSE, q.next_check_at = UTC_TIMESTAMP(6)
WHERE s.lifecycle = 'active';
