package com.example.learnweave.identity.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("identity_user")
public class IdentityUser {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String publicId;
    private String username;
    private String passwordHash;
    private String displayName;
    private String role;
    private String status;
    private Long authVersion;
    private Long version;
    private LocalDateTime passwordChangedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}