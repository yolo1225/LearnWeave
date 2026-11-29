package com.example.learnweave.identity.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

@Mapper
public interface IdentitySecurityEventMapper {
    @Insert("""
            INSERT INTO identity_security_event
                (event_id, actor_id, target_id, action, result, request_id, created_at)
            VALUES
                (#{eventId}, #{actorId}, #{targetId}, #{action}, 'succeeded', #{requestId}, #{createdAt})
            """)
    int insert(@Param("eventId") String eventId,
               @Param("actorId") String actorId,
               @Param("targetId") String targetId,
               @Param("action") String action,
               @Param("requestId") String requestId,
               @Param("createdAt") LocalDateTime createdAt);
}
