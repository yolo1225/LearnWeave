package com.example.learnweave.content.mapper;

import com.example.learnweave.content.entity.SourceIndexBuild;
import org.apache.ibatis.annotations.*;
import java.util.List;
import java.util.Map;

@Mapper
public interface SourceIndexMapper {
    @Select("SELECT * FROM content_index_builds WHERE public_id=#{id}")
    SourceIndexBuild build(String id);
    @Select("SELECT * FROM content_index_builds WHERE version_id=#{version} ORDER BY generation DESC LIMIT 1")
    SourceIndexBuild latest(String version);
    @Select("SELECT * FROM content_index_builds WHERE state IN ('queued','building') ORDER BY created_at LIMIT 10")
    List<SourceIndexBuild> pending();
    Integer lockQueue();
    @Select("SELECT COUNT(*) FROM content_index_builds WHERE state IN ('queued','building')")
    int activeCount();
    List<String> members(@Param("owner") String owner,@Param("collection") String collection);
    int sourceCount(@Param("owner") String owner,@Param("collection") String collection);
    List<Map<String,Object>> due();
    int discover();
    Map<String,Object> active(@Param("owner") String owner,@Param("source") String source,@Param("version") String version);
    List<Map<String,Object>> blocks(String revision);
    List<SourceIndexBuild> scope(@Param("owner") String owner,@Param("collection") String collection);
    List<SourceIndexBuild> heads(String owner);
    String lockCollection(@Param("owner") String owner,@Param("collection") String collection);
    Long lockSource(String source);
    @Insert("""
        INSERT INTO content_index_builds(public_id,source_id,version_id,revision_id,owner,epoch,profile,generation,
            lease_token,lease_until,deadline,input_hash,retry_of)
        VALUES(#{publicId},#{sourceId},#{versionId},#{revisionId},#{owner},#{epoch},#{profile},#{generation},
            #{leaseToken},UTC_TIMESTAMP(6)+INTERVAL 90 SECOND,UTC_TIMESTAMP(6)+INTERVAL 10 MINUTE,#{inputHash},#{retryOf})
        """)
    int insert(SourceIndexBuild build);
    @Update("UPDATE content_index_requests SET blocked_reason=#{reason},next_check_at=UTC_TIMESTAMP(6)+INTERVAL 30 SECOND WHERE revision_id=#{revision}")
    int blocked(@Param("revision") String revision,@Param("reason") String reason);
    @Update("UPDATE content_index_requests SET fulfilled=FALSE,blocked_reason='BUDGET_EXCEEDED',next_check_at=UTC_DATE()+INTERVAL 1 DAY WHERE revision_id=#{revision}")
    int deferBudget(String revision);
    @Update("UPDATE content_index_requests SET fulfilled=TRUE,blocked_reason=NULL WHERE revision_id=#{revision}")
    int fulfilled(String revision);
    @Select("SELECT blocked_reason FROM content_index_requests WHERE revision_id=#{revision}")
    String blockedReason(String revision);
    @Update("UPDATE content_index_builds SET task_id=#{task},state='building',updated_at=UTC_TIMESTAMP(6) WHERE public_id=#{id} AND state IN ('queued','building') AND deadline>UTC_TIMESTAMP(6)")
    int submitted(@Param("id") String id,@Param("task") String task);
    @Update("UPDATE content_index_builds SET lease_until=LEAST(deadline,UTC_TIMESTAMP(6)+INTERVAL 90 SECOND) WHERE public_id=#{id} AND state IN ('queued','building') AND deadline>UTC_TIMESTAMP(6)")
    int heartbeat(String id);
    @Update("UPDATE content_index_builds SET state='failed',failure_code=#{code},updated_at=UTC_TIMESTAMP(6) WHERE public_id=#{id} AND state IN ('queued','building')")
    int fail(@Param("id") String id,@Param("code") String code);
    @Update("UPDATE content_index_builds SET state='ready',manifest=#{manifest},manifest_hash=#{hash},chunk_count=#{count},updated_at=UTC_TIMESTAMP(6) WHERE public_id=#{id} AND state IN ('queued','building') AND lease_until>UTC_TIMESTAMP(6) AND deadline>UTC_TIMESTAMP(6)")
    int ready(@Param("id") String id,@Param("manifest") String manifest,@Param("hash") String hash,@Param("count") int count);
    @Insert("INSERT INTO content_index_heads(version_id,build_id) VALUES(#{version},#{build}) ON DUPLICATE KEY UPDATE build_id=VALUES(build_id),row_version=row_version+1")
    int head(@Param("version") String version,@Param("build") String build);
    @Select("SELECT build_id FROM content_index_heads WHERE version_id=#{version}")
    String headId(String version);
    @Select("SELECT request_hash FROM content_index_commands WHERE owner=#{owner} AND request_key=#{key}")
    String commandHash(@Param("owner") String owner,@Param("key") String key);
    @Select("SELECT build_id FROM content_index_commands WHERE owner=#{owner} AND request_key=#{key}")
    String commandBuild(@Param("owner") String owner,@Param("key") String key);
    @Insert("INSERT INTO content_index_commands(owner,request_key,request_hash,build_id) VALUES(#{owner},#{key},#{hash},#{build})")
    int command(@Param("owner") String owner,@Param("key") String key,@Param("hash") String hash,@Param("build") String build);
    @Select("SELECT * FROM content_index_builds WHERE source_id=#{source} AND cleaned=FALSE")
    List<SourceIndexBuild> forSource(String source);
    @Update("UPDATE content_index_builds SET state='revoked',manifest=NULL,failure_code='SOURCE_REVOKED' WHERE source_id=#{source}")
    int revoke(String source);
    int removeHeads(String source);
    @Update("UPDATE content_index_builds SET cleanup_id=#{cleanup} WHERE public_id=#{id}")
    int cleanup(@Param("id") String id,@Param("cleanup") String cleanup);
    @Update("UPDATE content_index_builds SET cleaned=TRUE,manifest=NULL WHERE public_id=#{id}")
    int cleaned(String id);
    @Select("SELECT * FROM content_index_builds WHERE cleaned=FALSE AND (state IN ('failed','revoked') OR (state='ready' AND updated_at<UTC_TIMESTAMP(6)-INTERVAL 24 HOUR)) ORDER BY updated_at LIMIT 10")
    List<SourceIndexBuild> obsolete();
}
