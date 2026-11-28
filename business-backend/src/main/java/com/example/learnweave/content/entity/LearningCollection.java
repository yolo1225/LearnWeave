package com.example.learnweave.content.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class LearningCollection {
    private Long id;
    private String collectionPublicId;
    private String ownerUserPublicId;
    private String name;
    private String visibility;

    private Long rowVersion;
    private String state; //active/deleted
    private LocalDateTime deletedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
