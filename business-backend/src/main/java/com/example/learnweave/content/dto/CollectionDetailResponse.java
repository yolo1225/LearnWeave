package com.example.learnweave.content.dto;

import java.time.Instant;

/** 集合详情只含公开字段和有效来源数，不返回 owner 或内部 id。 */
public record CollectionDetailResponse(
        String collectionId,
        String name,
        String state,
        long version,
        long sourceCount,
        Instant createdAt,
        Instant updatedAt
) {}