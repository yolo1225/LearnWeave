package com.example.learnweave.content.mapper;

import com.example.learnweave.content.entity.LearningCollection;
import org.apache.ibatis.annotations.*;
import java.time.LocalDateTime;
import java.util.List;

/** 集合 SQL 的唯一入口；每个面向用户的查询都必须绑定 owner。 */
@Mapper
public interface CollectionMapper {
    record CollectionView(String collectionPublicId, String name, String state, long version,
                          long sourceCount, LocalDateTime createdAt, LocalDateTime updatedAt) {}
    record CollectionState(String state, long version) {}

    @Insert("""
            INSERT INTO learning_collection
                (collection_public_id, owner_user_public_id, name, visibility,
                 created_at, updated_at)
            VALUES
                (#{collectionPublicId}, #{ownerUserPublicId}, #{name}, 'private',
                 #{createdAt}, #{updatedAt})
            """)
    int insert(LearningCollection collection);

    @Select("""
            SELECT id, collection_public_id AS collectionPublicId,
                   owner_user_public_id AS ownerUserPublicId, name, visibility,
                   row_version AS rowVersion, state, deleted_at AS deletedAt,
                   created_at AS createdAt, updated_at AS updatedAt
            FROM learning_collection
            WHERE owner_user_public_id = #{ownerUserPublicId} AND state = 'active'
            ORDER BY created_at DESC, id DESC
            """)
    List<LearningCollection> findAllByOwner(@Param("ownerUserPublicId") String ownerUserPublicId);

    @Select("""
            SELECT c.collection_public_id AS collectionPublicId, c.name, c.state,
                   c.row_version AS version,
                   (SELECT COUNT(*)
                    FROM content_collection_sources cs
                    JOIN content_sources s ON s.id = cs.source_id
                    WHERE cs.collection_id = c.id
                      AND s.owner = c.owner_user_public_id
                      AND s.lifecycle = 'active') AS sourceCount,
                   c.created_at AS createdAt, c.updated_at AS updatedAt
            FROM learning_collection c
            WHERE c.owner_user_public_id = #{owner}
              AND c.collection_public_id = #{collection}
              AND c.state = 'active'
            """)
    @ConstructorArgs({
            @Arg(column = "collectionPublicId", javaType = String.class),
            @Arg(column = "name", javaType = String.class),
            @Arg(column = "state", javaType = String.class),
            @Arg(column = "version", javaType = long.class),
            @Arg(column = "sourceCount", javaType = long.class),
            @Arg(column = "createdAt", javaType = LocalDateTime.class),
            @Arg(column = "updatedAt", javaType = LocalDateTime.class)
    })
    CollectionView findActiveView(@Param("owner") String owner,
                                  @Param("collection") String collection);

    // 写操作先锁集合当前版本，删除和上传登记据此串行化。
    @Select("""
            SELECT state, row_version AS version
            FROM learning_collection
            WHERE owner_user_public_id = #{owner} AND collection_public_id = #{collection}
            FOR UPDATE
            """)
    @ConstructorArgs({
            @Arg(column = "state", javaType = String.class),
            @Arg(column = "version", javaType = long.class)
    })
    CollectionState findOwnedState(@Param("owner") String owner,
                                   @Param("collection") String collection);

    @Update("""
            UPDATE learning_collection
            SET name = #{name}, row_version = row_version + 1,
                updated_at = #{now}
            WHERE owner_user_public_id = #{owner}
              AND collection_public_id = #{collection}
              AND state = 'active' AND row_version = #{expectedVersion}
            """)
    int rename(@Param("owner") String owner, @Param("collection") String collection,
               @Param("name") String name, @Param("expectedVersion") long expectedVersion,
               @Param("now") LocalDateTime now);

    // 这是锁定读，会看到最新已提交登记，而非事务早先建立的快照。
    @Select("""
            SELECT id FROM content_file_uploads
            WHERE owner=#{owner} AND collection_id=#{collection}
              AND state IN ('receiving','sealed') AND cancelled=FALSE
            FOR UPDATE
            """)
    List<Long> activeUploads(@Param("owner") String owner, @Param("collection") String collection);

    @Update("""
            UPDATE learning_collection
            SET state = 'deleted', deleted_at = #{now}, updated_at = #{now},
                row_version = row_version + 1
            WHERE owner_user_public_id = #{owner}
              AND collection_public_id = #{collection}
              AND state = 'active' AND row_version = #{expectedVersion}
            """)
    int softDelete(@Param("owner") String owner, @Param("collection") String collection,
                   @Param("expectedVersion") long expectedVersion,
                   @Param("now") LocalDateTime now);

    @Delete("""
            DELETE FROM content_collection_sources
            WHERE collection_id = (
                SELECT id FROM learning_collection
                WHERE owner_user_public_id = #{owner}
                  AND collection_public_id = #{collection}
            )
            """)
    int unlinkAllSources(@Param("owner") String owner, @Param("collection") String collection);
}