package com.example.learnweave.content.mapper;

import org.apache.ibatis.annotations.*;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface SourceDeletionMapper {
    record Root(long id, String lifecycle, long epoch) {}
    record Job(long id, String publicId, String owner, String sourcePublicId, long sourceId,
               String state, String stage, Long objectId, String uploadId, Long byteSize,
               int attempt, String failureCode, LocalDateTime requestedAt, LocalDateTime updatedAt) {}
    record Original(long objectId, String uploadId, long byteSize) {}
    record PdfArtifactToDelete(long jobId,String jobPublic,String uploadId,String artifactId,long byteSize,String owner,String state) {}

    @Select("SELECT id,lifecycle,epoch FROM content_sources WHERE owner=#{owner} AND public_id=#{source} FOR UPDATE")
    Root root(@Param("owner") String owner, @Param("source") String source);
    List<String> impact(@Param("source") long source);
    List<String> collections(@Param("source") long source);
    @Select("SELECT COUNT(*) FROM content_processing_jobs WHERE version_id IN (SELECT id FROM content_source_versions WHERE source_id=#{source})")
    int jobs(@Param("source") long source);
    @Select("SELECT COUNT(*) FROM content_parsing_revisions WHERE version_id IN (SELECT id FROM content_source_versions WHERE source_id=#{source})")
    int revisions(@Param("source") long source);
    int shared(@Param("source") long source);
    @Delete("DELETE FROM content_collection_sources WHERE collection_id=#{collection} AND link_id=#{link}")
    int unlink(@Param("collection") long collection, @Param("link") String link);
    // Session time zones can differ from UTC; queue deadlines must use the same clock as polling.
    @Insert("INSERT INTO content_source_deletions(public_id,source_id,next_attempt_at,requested_at,updated_at) VALUES(#{job},#{source},UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))")
    int enqueue(@Param("job") String job, @Param("source") long source);
    @Update("UPDATE content_sources SET lifecycle='deleting',epoch=epoch+1 WHERE id=#{source} AND lifecycle='active'")
    int revoke(@Param("source") long source);
    int cancel(@Param("source") long source);
    Job job(@Param("owner") String owner, @Param("source") String source);
    Job due();
    @Update("""
            UPDATE content_source_deletions SET state='running',attempt=attempt+1,
                lease_token=#{token},lease_until=UTC_TIMESTAMP(6)+INTERVAL 90 SECOND,updated_at=UTC_TIMESTAMP(6)
            WHERE id=#{id} AND next_attempt_at<=UTC_TIMESTAMP(6)
              AND (state='queued' OR (state='running' AND lease_until<=UTC_TIMESTAMP(6)))
            """)
    int claim(@Param("id") long id, @Param("token") String token);
    @Select("SELECT id FROM content_source_deletions WHERE id=#{id} AND state='running' AND lease_token=#{token} AND lease_until>UTC_TIMESTAMP(6) FOR UPDATE")
    Long fence(@Param("id") long id, @Param("token") String token);
    Original original(@Param("source") long source);
    @Delete("DELETE FROM content_collection_sources WHERE source_id=#{source}")
    int links(@Param("source") long source);
    int clearActive(@Param("source") long source);
    int blocks(@Param("source") long source);
    int revisionsDelete(@Param("source") long source);
    int retryLinks(@Param("source") long source);
    int jobsDelete(@Param("source") long source);
    int admissions(@Param("source") long source);
    List<PdfArtifactToDelete> pdfArtifacts(@Param("source") long source);
    int deletePdfArtifacts(@Param("source") long source);
    int deletePdfReviewPages(@Param("source") long source);
    int deletePdfReviewCandidates(@Param("source") long source);
    int refundPdfArtifactBytes(@Param("owner") String owner,@Param("used") long usedBytes,
                               @Param("reserved") long reservedBytes);
    @Delete("DELETE FROM content_source_versions WHERE source_id=#{source}")
    int versions(@Param("source") long source);
    @Select("SELECT COUNT(*) FROM content_source_versions WHERE object_id=#{object}")
    int references(@Param("object") long object);
    @Update("UPDATE content_source_objects SET deleting=TRUE WHERE id=#{object}")
    int markObject(@Param("object") long object);
    int planOriginal(@Param("job") long job, @Param("object") long object,
                     @Param("upload") String upload, @Param("bytes") long bytes);
    @Delete("DELETE FROM content_source_objects WHERE id=#{object} AND deleting=TRUE")
    int deleteObject(@Param("object") long object);
    @Update("UPDATE content_storage_usage SET used_bytes=used_bytes-#{bytes},row_version=row_version+1,updated_at=UTC_TIMESTAMP(6) WHERE owner=#{owner} AND used_bytes>=#{bytes}")
    int refund(@Param("owner") String owner, @Param("bytes") long bytes);
    @Update("UPDATE content_file_uploads SET state='cleaning',original_name='',next_cleanup_at=UTC_TIMESTAMP(6) WHERE upload_id=#{upload}")
    int retireUpload(@Param("upload") String upload);
    @Update("UPDATE content_sources SET lifecycle='deleted',title='' WHERE id=#{source}")
    int deleted(@Param("source") long source);
    @Update("UPDATE content_source_deletions SET state='succeeded',stage='done',failure_code=NULL,lease_token=NULL,lease_until=NULL,updated_at=UTC_TIMESTAMP(6) WHERE id=#{job}")
    int succeeded(@Param("job") long job);
    @Update("""
            UPDATE content_source_deletions SET state=IF(attempt>=5,'blocked','queued'),
                failure_code='CLEANUP_UNAVAILABLE',lease_token=NULL,lease_until=NULL,
                next_attempt_at=UTC_TIMESTAMP(6)+INTERVAL 1 MINUTE,updated_at=UTC_TIMESTAMP(6)
            WHERE id=#{id} AND state='running' AND lease_token=#{token}
            """)
    int failed(@Param("id") long id, @Param("token") String token);
    @Update("UPDATE content_source_deletions SET state='queued',attempt=0,failure_code=NULL,next_attempt_at=UTC_TIMESTAMP(6),updated_at=UTC_TIMESTAMP(6) WHERE id=#{id} AND state='blocked'")
    int retry(@Param("id") long id);
}
