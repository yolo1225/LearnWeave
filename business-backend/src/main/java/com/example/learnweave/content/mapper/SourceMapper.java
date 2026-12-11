package com.example.learnweave.content.mapper;

import org.apache.ibatis.annotations.*;

@Mapper
public interface SourceMapper {
    record StorageUsage(long usedBytes, long reservedBytes, long usedArtifactBytes, long reservedArtifactBytes) {}

    record Ticket(long id, String originalName, long declaredSize, long configVersion,
                  String publishedResponse, Integer publishedHttpStatus, boolean cancelled,
                  boolean externalProcessingConsent) {}
    record StoredObject(long id, long byteSize) {}
    record Version(long sourceId, String sourcePublicId, long versionId, String versionPublicId) {}
    // 已有账本时保持余额和版本，只有创建时写初始时间。
    @Insert("""
            INSERT INTO content_storage_usage (owner, created_at, updated_at)
            VALUES (#{owner}, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
            ON DUPLICATE KEY UPDATE id = id
            """)
    int ensureUsage(@Param("owner") String owner);

    // 事务结束前持有锁，调用方在同一事务中检查余额并写入预留。
    @Select("""
            SELECT used_bytes, reserved_bytes, used_artifact_bytes, reserved_artifact_bytes FROM content_storage_usage
            WHERE owner = #{owner}
            FOR UPDATE
            """)
    @ConstructorArgs({
            @Arg(column = "used_bytes", javaType = long.class),
            @Arg(column = "reserved_bytes", javaType = long.class),
            @Arg(column = "used_artifact_bytes", javaType = long.class),
            @Arg(column = "reserved_artifact_bytes", javaType = long.class)
    })
    StorageUsage lockUsage(@Param("owner") String owner);

    record UploadTicket(String uploadId, String originalName, long declaredSize, long configVersion,
                        java.time.LocalDateTime expiresAt, java.time.LocalDateTime confirmBy,
                        boolean cancelled, boolean externalProcessingConsent) {}

    @Select("SELECT id FROM identity_user WHERE public_id=#{owner} AND status='active' FOR UPDATE")
    Long lockActiveOwner(@Param("owner") String owner);

    @Select("""
            SELECT id FROM learning_collection
            WHERE owner_user_public_id=#{owner} AND collection_public_id=#{collection} AND state='active'
            FOR UPDATE
            """)
    Long lockCollection(@Param("owner") String owner, @Param("collection") String collection);

    @Select("""
            SELECT upload_id, original_name, declared_size, config_version, expires_at, confirm_by, cancelled,external_processing_consent
            FROM content_file_uploads
            WHERE owner=#{owner} AND collection_id=#{collection} AND request_key_hash=UNHEX(SHA2(#{key},256))
            """)
    @ConstructorArgs({
            @Arg(column="upload_id", javaType=String.class),
            @Arg(column="original_name", javaType=String.class),
            @Arg(column="declared_size", javaType=long.class),
            @Arg(column="config_version", javaType=long.class),
            @Arg(column="expires_at", javaType=java.time.LocalDateTime.class),
            @Arg(column="confirm_by", javaType=java.time.LocalDateTime.class),
            @Arg(column="cancelled", javaType=boolean.class),
            @Arg(column="external_processing_consent", javaType=boolean.class)
    })
    UploadTicket findTicket(@Param("owner") String owner, @Param("collection") String collection,
                            @Param("key") String key);

    @org.apache.ibatis.annotations.Update("""
            UPDATE content_storage_usage SET reserved_bytes=reserved_bytes+#{bytes},
                row_version=row_version+1, updated_at=UTC_TIMESTAMP(6)
            WHERE owner=#{owner}
            """)
    int reserve(@Param("owner") String owner, @Param("bytes") long bytes);

    // 登记和空间预留在同一个事务内提交。
    // 复杂 SQL 与结果映射位于 mapper/content/SourceMapper.xml。
    int insertTicket(@Param("owner") String owner, @Param("collection") String collection,
                     @Param("key") String key, @Param("ticket") UploadTicket ticket);

    @Select("""
            SELECT COUNT(*) FROM content_file_uploads
            WHERE owner=#{owner} AND state IN ('receiving','sealed') AND cancelled=FALSE
            """)
    int pendingCount(@Param("owner") String owner);

    // 先按本人集合取得登记，再使用条件更新领取验证租约。
    @Select("SELECT id,original_name,declared_size,config_version,published_response,published_http_status,cancelled,external_processing_consent FROM content_file_uploads WHERE owner=#{owner} AND collection_id=#{collection} AND upload_id=#{upload} FOR UPDATE")
    @ConstructorArgs({
            @Arg(column="id", javaType=long.class),
            @Arg(column="original_name", javaType=String.class),
            @Arg(column="declared_size", javaType=long.class),
            @Arg(column="config_version", javaType=long.class),
            @Arg(column="published_response", javaType=String.class),
            @Arg(column="published_http_status", javaType=Integer.class),
            @Arg(column="cancelled", javaType=boolean.class),
            @Arg(column="external_processing_consent", javaType=boolean.class)
    })
    Ticket ticket(@Param("owner") String owner, @Param("collection") String collection, @Param("upload") String upload);

    // 复杂 SQL 与结果映射位于 mapper/content/SourceMapper.xml。
    int claim(@Param("id") long id, @Param("token") String token);

    @Update("UPDATE content_file_uploads SET lease_token=NULL,lease_until=NULL WHERE id=#{id} AND lease_token=#{token}")
    int release(@Param("id") long id, @Param("token") String token);

    @Update("UPDATE content_file_uploads SET state='sealed',raw_sha256=UNHEX(#{digest}),byte_size=declared_size WHERE id=#{id} AND state='receiving' AND cancelled=FALSE AND lease_token=#{token} AND lease_until>UTC_TIMESTAMP(6)")
    int seal(@Param("id") long id, @Param("token") String token, @Param("digest") String digest);

    @Select("SELECT id,byte_size FROM content_source_objects WHERE owner=#{owner} AND digest=UNHEX(#{digest}) AND deleting=FALSE ORDER BY id DESC LIMIT 1")
    StoredObject object(@Param("owner") String owner, @Param("digest") String digest);

    // A raw object being erased cannot acquire new references during external deletion.
    @Select("SELECT deleting FROM content_source_objects WHERE id=#{object}")
    boolean objectDeleting(@Param("object") long object);

    @Select("SELECT lifecycle FROM content_sources WHERE id=#{source} FOR UPDATE")
    String lockLifecycle(@Param("source") long source);

    // Authorization-root join and lock live in XML alongside the worker queries.
    Long lockActiveVersion(@Param("version") long version);

    @Select("SELECT id FROM content_sources WHERE owner=#{owner} AND public_id=#{source} AND lifecycle='active' FOR UPDATE")
    Long lockReadable(@Param("owner") String owner, @Param("source") String source);

    @Insert("INSERT INTO content_source_objects(upload_id,owner,digest,byte_size) VALUES(#{upload},#{owner},UNHEX(#{digest}),#{bytes})")
    int addObject(@Param("upload") long upload, @Param("owner") String owner, @Param("digest") String digest, @Param("bytes") long bytes);

    // 复杂 SQL 与结果映射位于 mapper/content/SourceMapper.xml。
    Version canonical(@Param("object") long object, @Param("media") String media);

    @Insert("INSERT INTO content_sources(public_id,owner,title,created_at) VALUES(#{source},#{owner},#{title},UTC_TIMESTAMP(6))")
    int addSource(@Param("source") String source, @Param("owner") String owner, @Param("title") String title);

    @Insert("INSERT INTO content_source_versions(public_id,source_id,object_id,media_type,format) SELECT #{version},id,#{object},#{media},#{format} FROM content_sources WHERE public_id=#{source}")
    int addVersion(@Param("version") String version, @Param("source") String source, @Param("object") long object, @Param("media") String media, @Param("format") String format);

    @Insert("INSERT INTO content_source_admissions(object_id,media_type,version_id) SELECT #{object},#{media},id FROM content_source_versions WHERE public_id=#{version}")
    int admit(@Param("object") long object, @Param("media") String media, @Param("version") String version);

    @Insert("INSERT INTO content_collection_sources(collection_id,source_id,version_id,link_id,created_at) VALUES(#{collection},#{source},#{version},UUID(),UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE id=id")
    int link(@Param("collection") long collection, @Param("source") long source, @Param("version") long version);

    @Insert("INSERT INTO content_processing_jobs(public_id,version_id,processor_version,config_hash,updated_at) VALUES(#{job},#{version},#{processor},#{hash},UTC_TIMESTAMP(6))")
    int queue(@Param("job") String job, @Param("version") long version, @Param("processor") String processor, @Param("hash") String hash);

    @Select("SELECT public_id FROM content_processing_jobs WHERE version_id=#{version} AND retry_of IS NULL ORDER BY id LIMIT 1")
    String initialJob(@Param("version") long version);

    @Update("UPDATE content_storage_usage SET reserved_bytes=reserved_bytes-#{bytes},used_bytes=used_bytes+#{used},row_version=row_version+1,updated_at=UTC_TIMESTAMP(6) WHERE owner=#{owner} AND reserved_bytes>=#{bytes}")
    int settle(@Param("owner") String owner, @Param("bytes") long bytes, @Param("used") long used);

    @Update("UPDATE content_file_uploads SET state=#{state},reserved_bytes=0,published_http_status=#{status},published_response=#{response},lease_token=NULL,lease_until=NULL,next_cleanup_at=confirm_by+INTERVAL 2 MINUTE,updated_at=UTC_TIMESTAMP(6) WHERE id=#{id} AND state='sealed' AND cancelled=FALSE")
    int finish(@Param("id") long id, @Param("state") String state, @Param("status") int status, @Param("response") String response);

    record Work(long id,String jobPublic,long versionId,String versionPublic,String uploadId,
                long byteSize,String digest,String mediaType,String processorVersion,String configHash,
                long configVersion,int attempt, byte[] resultTokenHash, String owner, String sourcePublicId,
                boolean externalProcessingConsent) {}
    record Job(long id,long versionId,String jobId,String state,int attempt,String failureCode,
               boolean retryable,String resultId,java.time.LocalDateTime updatedAt,String processorVersion,String configHash) {}
    record TextHead(long id,String revision,String format) {}
    record UploadView(String state,java.time.LocalDateTime expiresAt,java.time.LocalDateTime confirmBy,
                      String publishedResponse, boolean cancelled, String cleanupState,
                      java.time.LocalDateTime updatedAt) {}
    record Candidate(long id,String owner,String uploadId,long reservedBytes) {}

    // SKIP LOCKED 只用于队列领取，避免工作器争抢同一个任务。
    // 复杂 SQL 与结果映射位于 mapper/content/SourceMapper.xml。
    Work next();

    Work processingInput(@Param("job") String job, @Param("attempt") int attempt,
                         @Param("token") String token);

    Work pdfProcessingInput(@Param("job") String job, @Param("attempt") int attempt,
                            @Param("token") String token);
    Work dispatchedPdfInput(@Param("job") String job, @Param("attempt") int attempt);

    int dispatchPdf(@Param("id") long id, @Param("token") String token,
                    @Param("configVersion") long configVersion);
    int failPdf(@Param("id") long id, @Param("tokenHash") String tokenHash, @Param("code") String code);
    int failPdfReview(@Param("id") long id, @Param("token") String token, @Param("code") String code);
    int savePdfCandidate(@Param("id") long id, @Param("attempt") int attempt,
                         @Param("inputHash") String inputHash, @Param("configHash") String configHash,
                         @Param("configVersion") long configVersion, @Param("candidate") String candidate,
                         @Param("candidateHash") String candidateHash);
    int insertPdfPage(@Param("id") long id, @Param("page") int page);
    java.util.Map<String,Object> pdfArtifact(@Param("job") long job, @Param("artifact") String artifact);
    int insertPdfArtifact(@Param("job") long job, @Param("artifact") String artifact,
            @Param("page") int page, @Param("mediaType") String mediaType, @Param("bytes") long bytes,
            @Param("width") int width, @Param("height") int height, @Param("sha256") String sha256);
    int activatePdfArtifact(@Param("job") long job, @Param("artifact") String artifact);
    int accountPdfArtifactBytes(@Param("owner") String owner, @Param("bytes") long bytes);
    int reservePdfArtifactBytes(@Param("owner") String owner, @Param("bytes") long bytes,
                                @Param("quota") long quota);
    int settlePdfArtifactBytes(@Param("owner") String owner, @Param("bytes") long bytes);
    java.util.Map<String,Object> publishedPdfArtifact(@Param("owner") String owner,@Param("source") String source,
        @Param("version") String version,@Param("artifact") String artifact);
    java.util.Map<String,Object> pdfCandidate(@Param("owner") String owner, @Param("source") String source,
                                               @Param("version") String version, @Param("job") String job);
    java.util.Map<String,Object> pdfCandidateForJob(@Param("owner") String owner, @Param("job") String job);
    java.util.List<java.util.Map<String,Object>> pdfPages(@Param("job") long job);
    java.util.List<java.util.Map<String,Object>> pdfBlocks(@Param("job") long job);
    int updatePdfPage(@Param("job") long job, @Param("page") int page,
                      @Param("expectedVersion") long expectedVersion, @Param("body") String body,
                      @Param("candidate") String candidate, @Param("status") String status);
    int reviewedPdfPage(@Param("job") long job,@Param("page") int page,
                        @Param("expectedVersion") long expectedVersion,@Param("candidate") String candidate,
                        @Param("status") String status);
    Long lockPdfReview(@Param("job") long job, @Param("version") long version);
    int publishPdfRevision(@Param("revision") String revision, @Param("version") long version,
                           @Param("job") long job);
    int pdfBlock(@Param("revision") String revision, @Param("blockId") String blockId,
                 @Param("kind") String kind, @Param("ordinal") int ordinal,
                 @Param("start") int start, @Param("end") int end,
                 @Param("body") String body, @Param("locator") String locator, @Param("payload") String payload);
    int linkPdfArtifact(@Param("revision") String revision, @Param("blockId") String blockId,
                        @Param("artifact") String artifact, @Param("purpose") String purpose);
    int succeedPdf(@Param("job") long job);
    int pdfArtifactsReady(@Param("job") long job);

    @Update("""
            UPDATE content_processing_jobs SET state='running',attempt=attempt+1,lease_token=#{token},lease_until=UTC_TIMESTAMP(6)+INTERVAL 90 SECOND,updated_at=UTC_TIMESTAMP(6) WHERE id=#{id} AND state='queued'
            """)
    int start(@Param("id") long id, @Param("token") String token);

    @Select("""
            SELECT id FROM content_processing_jobs WHERE id=#{id} AND state='running' AND lease_token=#{token} AND attempt=#{attempt} AND lease_until>UTC_TIMESTAMP(6) FOR UPDATE
            """)
    Long lockRunning(@Param("id") long id, @Param("token") String token, @Param("attempt") int attempt);

    @Insert("""
            INSERT INTO content_parsing_revisions(public_id,version_id,job_id) VALUES(#{publicId},#{version},#{job})
            """)
    int revision(@Param("publicId") String publicId, @Param("version") long version, @Param("job") long job);

    // 复杂 SQL 与结果映射位于 mapper/content/SourceMapper.xml。
    int block(@Param("revision") String revision, @Param("blockId") String blockId, @Param("ordinal") int ordinal, @Param("start") int start, @Param("end") int end, @Param("text") String text);

    // 复杂 SQL 与结果映射位于 mapper/content/SourceMapper.xml。
    int activate(@Param("version") long version, @Param("revision") String revision);

    @Update("""
            UPDATE content_processing_jobs SET state='succeeded',lease_token=NULL,lease_until=NULL,updated_at=UTC_TIMESTAMP(6) WHERE id=#{id}
            """)
    int succeed(@Param("id") long id);

    @Update("""
            UPDATE content_processing_jobs SET state='failed',failure_code=#{code},retryable=#{retryable},lease_token=NULL,lease_until=NULL,updated_at=UTC_TIMESTAMP(6) WHERE id=#{id} AND state='running' AND lease_token=#{token} AND lease_until>UTC_TIMESTAMP(6)
            """)
    int fail(@Param("id") long id, @Param("token") String token, @Param("code") String code, @Param("retryable") boolean retryable);

    @Update("""
            UPDATE content_processing_jobs SET state='failed',failure_code='WORKER_INTERRUPTED',retryable=TRUE,lease_token=NULL,lease_until=NULL,updated_at=UTC_TIMESTAMP(6) WHERE state='running' AND lease_until<=UTC_TIMESTAMP(6)
            """)
    int recover();

    // 复杂 SQL 与结果映射位于 mapper/content/SourceMapper.xml。
    Job job(@Param("owner") String owner, @Param("source") String source, @Param("version") String version, @Param("job") String job);

    @Select("""
            SELECT public_id FROM content_processing_jobs WHERE retry_of=#{job}
            """)
    String nextRetry(@Param("job") long job);

    @Insert("""
            INSERT INTO content_processing_jobs(public_id,retry_of,version_id,processor_version,config_hash,updated_at) VALUES(#{id},#{old},#{version},#{processor},#{hash},UTC_TIMESTAMP(6))
            """)
    int retry(@Param("id") String id, @Param("old") long old, @Param("version") long version, @Param("processor") String processor, @Param("hash") String hash);

    // 复杂 SQL 与结果映射位于 mapper/content/SourceMapper.xml。
    TextHead textHead(@Param("owner") String owner, @Param("source") String source, @Param("version") String version);

    int indexRequest(@Param("revision") String revision);
    boolean searchable(@Param("version") String version);

    // 复杂 SQL 与结果映射位于 mapper/content/SourceMapper.xml。
    java.util.List<String> bodies(@Param("revision") String revision);
    java.util.List<java.util.Map<String,Object>> revisionBlocks(@Param("revision") String revision);

    @Select("""
            SELECT state,expires_at,confirm_by,published_response,cancelled,cleanup_state,updated_at FROM content_file_uploads WHERE owner=#{owner} AND collection_id=#{collection} AND upload_id=#{upload}
            """)
    @ConstructorArgs({
            @Arg(column="state", javaType=String.class),
            @Arg(column="expires_at", javaType=java.time.LocalDateTime.class),
            @Arg(column="confirm_by", javaType=java.time.LocalDateTime.class),
            @Arg(column="published_response", javaType=String.class),
            @Arg(column="cancelled", javaType=boolean.class),
            @Arg(column="cleanup_state", javaType=String.class),
            @Arg(column="updated_at", javaType=java.time.LocalDateTime.class)
    })
    UploadView uploadView(@Param("owner") String owner, @Param("collection") String collection, @Param("upload") String upload);

    @Update("UPDATE content_file_uploads SET cancelled=TRUE,cleanup_state=IF(state IN ('cleaning','cleaned'),cleanup_state,'pending'),next_cleanup_at=IF(state IN ('cleaning','cleaned'),next_cleanup_at,GREATEST(confirm_by+INTERVAL 2 MINUTE,UTC_TIMESTAMP(6))),updated_at=UTC_TIMESTAMP(6),lease_token=NULL,lease_until=NULL WHERE id=#{id} AND owner=#{owner} AND collection_id=#{collection} AND cancelled=FALSE AND published_response IS NULL AND state IN ('receiving','sealed','cleaning','cleaned')")
    int cancelUpload(@Param("id") long id, @Param("owner") String owner, @Param("collection") String collection);

    @Select("SELECT cancelled FROM content_file_uploads WHERE id=#{id}")
    boolean isCancelled(@Param("id") long id);

    @Select("SELECT id FROM learning_collection WHERE owner_user_public_id=#{owner} AND collection_public_id=#{collection} FOR UPDATE")
    Long lockOwnedCollectionForCancellation(@Param("owner") String owner, @Param("collection") String collection);

    // 复杂 SQL 与结果映射位于 mapper/content/SourceMapper.xml。
    java.util.List<Candidate> due();

    // 复杂 SQL 与结果映射位于 mapper/content/SourceMapper.xml。
    int claimCleanup(@Param("id") long id, @Param("reserved") long reserved);

    @Update("UPDATE content_file_uploads SET state='cleaned',cleanup_state='succeeded',reserved_bytes=0,next_cleanup_at=IF(confirm_by+INTERVAL 7 DAY>UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)+INTERVAL 1 HOUR,NULL),updated_at=UTC_TIMESTAMP(6) WHERE id=#{id} AND state='cleaning' AND reserved_bytes=#{reserved}")
    int finishCleanup(@Param("id") long id, @Param("reserved") long reserved);

    @Update("UPDATE content_file_uploads SET cleanup_state='blocked',failure_code='SOURCE_STORAGE_UNAVAILABLE',next_cleanup_at=UTC_TIMESTAMP(6)+INTERVAL 5 MINUTE,updated_at=UTC_TIMESTAMP(6) WHERE id=#{id} AND state='cleaning'")
    int blockCleanup(@Param("id") long id);

    @Select("SELECT id FROM learning_collection WHERE owner_user_public_id=#{owner} AND collection_public_id=#{collection} AND state='active'")
    Long ownedCollection(@Param("owner") String owner, @Param("collection") String collection);

    record SourceListRow(String linkId, java.time.LocalDateTime linkedAt, long linkVersion,
                         String sourceId, String title, java.time.LocalDateTime createdAt,
                         String sourceVersionId, String mediaType, String format, long byteSize,
                         String parsingRevisionId) {}

    // 只读摘要，授权谓词下推到 SQL；联合游标用于相同时间戳下的稳定排序。
    // 复杂 SQL 与结果映射位于 mapper/content/SourceMapper.xml。
    java.util.List<SourceListRow> listSources(@Param("owner") String owner, @Param("collection") String collection,
                                             @Param("afterAt") java.time.LocalDateTime afterAt,
                                             @Param("afterId") String afterId, @Param("fetch") int fetch);


    // 添加到 SourceMapper 接口内部；LocalDateTime 已通过全限定名使用，不需新增 import。
    record SourceDetailRow(String sourceId, String title, java.time.LocalDateTime createdAt,
                           String sourceVersionId, String mediaType, String format, long byteSize,
                           String parsingRevisionId, String jobId, String jobState, Integer attempt,
                           String failureCode, Boolean retryable, String resultId,
                           java.time.LocalDateTime jobUpdatedAt) {}

    record OriginalRow(String sourceId, String versionId, String uploadId, String originalName,
                       String mediaType, long byteSize, long epoch) {}

    // 复杂关联 SQL 在 SourceMapper.xml 中维护，避免把结果映射散落在注解里。
    SourceDetailRow sourceDetail(@Param("owner") String owner, @Param("source") String source);
    OriginalRow original(@Param("owner") String owner, @Param("source") String source,
                         @Param("version") String version);
    Long activeEpoch(@Param("owner") String owner, @Param("source") String source,
                     @Param("version") String version);
}
