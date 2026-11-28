package com.example.learnweave.content.service.impl;

import com.example.learnweave.common.BusinessException;
import com.example.learnweave.content.dto.*;
import com.example.learnweave.content.entity.LearningCollection;
import com.example.learnweave.content.mapper.CollectionMapper;
import com.example.learnweave.content.service.CollectionService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 集合规则与关联事务在 Service，SQL 留在 Mapper。 */
@Service
public class CollectionServiceImpl implements CollectionService {
    private final CollectionMapper mapper;

    public CollectionServiceImpl(CollectionMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    @Transactional
    public CollectionResponse create(String owner, CreateCollectionRequest request) {
        requireOwner(owner);
        String name = validateName(request.name());
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        LearningCollection row = new LearningCollection();
        row.setCollectionPublicId(UUID.randomUUID().toString());
        row.setOwnerUserPublicId(owner);
        row.setName(name);
        row.setVisibility("private");
        row.setCreatedAt(now);
        row.setUpdatedAt(now);
        mapper.insert(row);
        return new CollectionResponse(row.getCollectionPublicId(), name, "private",
                now.toInstant(ZoneOffset.UTC));
    }

    @Override
    @Transactional(readOnly = true)
    public List<CollectionResponse> listMine(String owner) {
        requireOwner(owner);
        return mapper.findAllByOwner(owner).stream()
                .map(row -> new CollectionResponse(row.getCollectionPublicId(), row.getName(),
                        row.getVisibility(), row.getCreatedAt().toInstant(ZoneOffset.UTC)))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public CollectionDetailResponse get(String owner, String collectionId) {
        requireOwner(owner);
        return toResponse(requireActive(owner, collectionId));
    }

    @Override
    @Transactional
    public CollectionDetailResponse rename(String owner, String collectionId,
                                           RenameCollectionRequest request) {
        requireOwner(owner);
        String name = validateName(request.name());
        requireActiveAndVersion(owner, collectionId, request.expectedVersion());
        int changed = mapper.rename(owner, collectionId, name, request.expectedVersion(),
                LocalDateTime.now(ZoneOffset.UTC));
        if (changed != 1) classifyConflict(owner, collectionId, false);
        return toResponse(requireActive(owner, collectionId));
    }

    @Override
    @Transactional
    public void delete(String owner, String collectionId, long expectedVersion) {
        requireOwner(owner);
        CollectionMapper.CollectionState state = requireOwned(owner, collectionId);
        // 墓碑重放是幂等成功；它不会再次删除来源或扣减空间。
        if ("deleted".equals(state.state())) return;
        if (state.version() != expectedVersion) versionConflict();
        // 活跃上传仍依赖集合完成确认；先取消或过期回收，避免创建孤儿登记。
        if (!mapper.activeUploads(owner, collectionId).isEmpty()) {
            throw new BusinessException(HttpStatus.CONFLICT, "UPLOADS_ACTIVE",
                    "请先取消或等待集合中的上传登记结束");
        }
        int changed = mapper.softDelete(owner, collectionId, expectedVersion,
                LocalDateTime.now(ZoneOffset.UTC));
        if (changed != 1) classifyConflict(owner, collectionId, true);
        mapper.unlinkAllSources(owner, collectionId);
    }

    private CollectionDetailResponse toResponse(CollectionMapper.CollectionView row) {
        return new CollectionDetailResponse(row.collectionPublicId(), row.name(), row.state(),
                row.version(), row.sourceCount(), row.createdAt().toInstant(ZoneOffset.UTC),
                row.updatedAt().toInstant(ZoneOffset.UTC));
    }

    private CollectionMapper.CollectionView requireActive(String owner, String id) {
        CollectionMapper.CollectionView row = mapper.findActiveView(owner, id);
        if (row == null) throw notFound();
        return row;
    }

    private CollectionMapper.CollectionState requireOwned(String owner, String id) {
        CollectionMapper.CollectionState row = mapper.findOwnedState(owner, id);
        if (row == null) throw notFound();
        return row;
    }

    private void requireActiveAndVersion(String owner, String id, long expected) {
        CollectionMapper.CollectionState row = requireOwned(owner, id);
        if (!"active".equals(row.state())) throw notFound();
        if (row.version() != expected) versionConflict();
    }

    private void classifyConflict(String owner, String id, boolean deleting) {
        CollectionMapper.CollectionState current = mapper.findOwnedState(owner, id);
        if (current == null || !"active".equals(current.state())) {
            if (deleting && current != null && "deleted".equals(current.state())) return;
            throw notFound();
        }
        versionConflict();
    }

    private String validateName(String raw) {
        String name = raw == null ? "" : raw.strip();
        int points = name.codePointCount(0, name.length());
        if (points < 1 || points > 100 || name.codePoints().anyMatch(Character::isISOControl)) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_ERROR",
                    "集合名称校验失败", Map.of("name", "集合名称须为1～100个字符且不能包含控制字符"));
        }
        return name;
    }

    private void requireOwner(String owner) {
        if (owner == null || owner.isBlank()) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请重新登录");
        }
    }

    private BusinessException notFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "COLLECTION_NOT_FOUND", "集合不存在");
    }

    private void versionConflict() {
        throw new BusinessException(HttpStatus.CONFLICT, "VERSION_CONFLICT", "集合已被其他请求更新，请重新读取");
    }
}