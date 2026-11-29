package com.example.learnweave.identity.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.learnweave.identity.entity.IdentityUser;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.apache.ibatis.annotations.Mapper;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface IdentityUserMapper extends BaseMapper<IdentityUser> {
    @Select("SELECT id FROM identity_admin_guard WHERE id = 1 FOR UPDATE")
    Integer lockAdminGuard();

    @Select("SELECT COUNT(*) FROM identity_user WHERE role = 'admin' AND status = 'active'")
    long countActiveAdmins();

    List<IdentityUser> lockUsers(@Param("actorId") String actorId,
                                 @Param("targetId") String targetId);

    @Update("""
            UPDATE identity_user
            SET password_hash = #{passwordHash}, password_changed_at = #{now},
                auth_version = auth_version + 1, version = version + 1, updated_at = #{now}
            WHERE id = #{id} AND version = #{expectedVersion}
            """)
    int changePassword(@Param("id") long id,
                       @Param("expectedVersion") long expectedVersion,
                       @Param("passwordHash") String passwordHash,
                       @Param("now") LocalDateTime now);

    @Update("""
            UPDATE identity_user
            SET status = #{status}, auth_version = auth_version + 1,
                version = version + 1, updated_at = #{now}
            WHERE id = #{id} AND version = #{expectedVersion}
            """)
    int changeStatus(@Param("id") long id,
                     @Param("expectedVersion") long expectedVersion,
                     @Param("status") String status,
                     @Param("now") LocalDateTime now);

    @Update("""
            UPDATE identity_user
            SET role = #{role}, auth_version = auth_version + 1,
                version = version + 1, updated_at = #{now}
            WHERE id = #{id} AND version = #{expectedVersion}
            """)
    int changeRole(@Param("id") long id,
                   @Param("expectedVersion") long expectedVersion,
                   @Param("role") String role,
                   @Param("now") LocalDateTime now);

    @Update("""
            UPDATE identity_user
            SET password_hash = #{passwordHash}, password_changed_at = #{now},
                auth_version = auth_version + 1, version = version + 1, updated_at = #{now}
            WHERE id = #{id} AND version = #{expectedVersion}
            """)
    int resetPassword(@Param("id") long id,
                      @Param("expectedVersion") long expectedVersion,
                      @Param("passwordHash") String passwordHash,
                      @Param("now") LocalDateTime now);

    @Update("""
            UPDATE identity_user
            SET auth_version = auth_version + 1, updated_at = #{now}
            WHERE id = #{id}
            """)
    int revokeSessions(@Param("id") long id, @Param("now") LocalDateTime now);

    List<AdminUserRow> listAdminUsers(@Param("status") String status,
                                      @Param("after") String after,
                                      @Param("limit") int limit);
}
