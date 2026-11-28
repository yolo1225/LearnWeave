package com.example.learnweave.content.service;

import com.example.learnweave.content.dto.CollectionDetailResponse;
import com.example.learnweave.content.dto.CollectionResponse;
import com.example.learnweave.content.dto.CreateCollectionRequest;
import com.example.learnweave.content.dto.RenameCollectionRequest;
import java.util.List;

/** M2 向 Controller 提供集合管理能力。 */
public interface CollectionService {
    CollectionResponse create(String owner, CreateCollectionRequest request);
    List<CollectionResponse> listMine(String owner);
    CollectionDetailResponse get(String owner, String collectionId);
    CollectionDetailResponse rename(String owner, String collectionId, RenameCollectionRequest request);
    void delete(String owner, String collectionId, long expectedVersion);
}