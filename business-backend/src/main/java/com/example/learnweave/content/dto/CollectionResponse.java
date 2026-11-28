package com.example.learnweave.content.dto;

import java.time.Instant;

public record CollectionResponse(
        String collectionId,
        String name,
        String visibility,
        Instant createdAt
) {
}
