package com.example.learnweave.content.entity;

import lombok.Data;

/** 内部持久化对象，绝不能直接序列化为公开响应。 */
@Data
public class SourceIndexBuild {
    private String publicId, sourceId, versionId, revisionId, owner, profile, state;
    private String leaseToken, inputHash, taskId, manifest, manifestHash, failureCode, retryOf, cleanupId;
    private long epoch;
    private int generation, attempt, chunkCount;
    private boolean cleaned;
    private java.time.LocalDateTime leaseUntil, deadline, createdAt, updatedAt;
}
