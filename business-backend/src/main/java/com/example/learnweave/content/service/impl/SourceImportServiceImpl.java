package com.example.learnweave.content.service.impl;

import com.example.learnweave.common.BusinessException;
import com.example.learnweave.content.mapper.SourceMapper;
import com.example.learnweave.content.mapper.SourceMapper.UploadTicket;
import com.example.learnweave.content.storage.SourceProcessingClient;
import com.example.learnweave.content.service.SourceImportService;
import com.example.learnweave.content.storage.SourceFileStorage;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Service
public class SourceImportServiceImpl implements SourceImportService {
    private static final long QUOTA_BYTES = 200L * 1024 * 1024;
    private final SourceMapper mapper;
    private final SourceAcceptancePolicy policy;
    private final SourceFileStorage storage;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final SourceListCursor cursors;

    private record Reservation(UploadTicket ticket, boolean replayed) {}

    public SourceImportServiceImpl(SourceMapper mapper, SourceAcceptancePolicy policy,
                                   SourceFileStorage storage, PlatformTransactionManager manager,
                                   ObjectMapper json, SourceListCursor cursors) {
        this.mapper = mapper;
        this.policy = policy;
        this.storage = storage;
        this.tx = new TransactionTemplate(manager);
        this.json = json;
        this.cursors = cursors;
    }

    @Override
    public Preparation prepare(String owner, String collection, String key, String fileName, long bytes) {
        if (!key.matches("[!-~]{16,128}")) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY", "请求键格式无效");
        }
        policy.validateDeclaration(fileName, bytes);
        Reservation reservation = tx.execute(status -> {
            // 身份、额度、集合使用一致锁序，签名不占用这些锁。
            if (mapper.lockActiveOwner(owner) == null) {
                throw new BusinessException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请重新登录");
            }
            mapper.ensureUsage(owner);
            var usage = mapper.lockUsage(owner);
            if (mapper.lockCollection(owner, collection) == null) {
                throw new BusinessException(HttpStatus.NOT_FOUND, "COLLECTION_NOT_FOUND", "集合不存在");
            }
            var existing = mapper.findTicket(owner, collection, key);
            if (existing != null) {
                if (existing.cancelled()) {
                    throw new BusinessException(HttpStatus.CONFLICT, "UPLOAD_CANCELLED", "上传已取消，请重新申请");
                }
                if (!existing.originalName().equals(fileName) || existing.declaredSize() != bytes) {
                    throw new BusinessException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT", "请求键已用于另一文件");
                }
                return new Reservation(existing, true);
            }
            if (usage.usedBytes() + usage.reservedBytes() + bytes > QUOTA_BYTES) {
                throw new BusinessException(HttpStatus.CONFLICT, "STORAGE_QUOTA_EXCEEDED", "资料空间不足");
            }
            if (mapper.pendingCount(owner) >= 2) {
                throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS, "UPLOAD_LIMIT", "请先处理已有上传");
            }
            var expires = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS).plusMinutes(5);
            var ticket = new UploadTicket(UUID.randomUUID().toString(), fileName, bytes,
                    expires, expires.plusMinutes(5), false);
            mapper.reserve(owner, bytes);
            mapper.insertTicket(owner, collection, key, ticket);
            return new Reservation(ticket, false);
        });
        var ticket = reservation.ticket();
        var expiresAt = ticket.expiresAt().toInstant(ZoneOffset.UTC);
        if (!expiresAt.isAfter(java.time.Instant.now())) {
            throw new BusinessException(HttpStatus.GONE, "UPLOAD_EXPIRED", "上传授权已过期");
        }
        var upload = storage.signPut(UUID.fromString(ticket.uploadId()), ticket.declaredSize(), expiresAt);
        return new Preparation(new Prepared(ticket.uploadId(), expiresAt,
                ticket.confirmBy().toInstant(ZoneOffset.UTC), upload), reservation.replayed());
    }

    @Override
    public Completion complete(String owner, String collection, String upload) {
        String token = UUID.randomUUID().toString();
        var ticket = tx.execute(status -> {
            lockPublication(owner, collection);
            var row = mapper.ticket(owner, collection, upload);
            if (row == null) {
                throw new BusinessException(HttpStatus.NOT_FOUND, "UPLOAD_NOT_FOUND", "上传登记不存在");
            }
            if (row.cancelled()) {
                throw new BusinessException(HttpStatus.CONFLICT, "UPLOAD_CANCELLED", "上传已取消");
            }
            if (row.publishedResponse() == null && mapper.claim(row.id(), token) != 1) {
                throw new BusinessException(HttpStatus.CONFLICT, "UPLOAD_NOT_CLAIMABLE", "登记正在核验或已过期");
            }
            return row;
        });
        if (ticket.publishedResponse() != null) {
            return new Completion(ticket.publishedHttpStatus(),
                    json.readValue(ticket.publishedResponse(), Published.class));
        }

        UUID uploadId = UUID.fromString(upload);
        long bytes = ticket.declaredSize();
        try {
            if (storage.headSize(uploadId) != bytes) {
                throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "SOURCE_SIZE_MISMATCH", "文件大小与登记不符");
            }
            var verified = storage.read(uploadId, stream -> policy.inspect(stream, bytes));
            var format = policy.validateDeclaration(ticket.originalName(), bytes);

            return tx.execute(status -> {
                long collectionId = lockPublication(owner, collection);
                if (mapper.seal(ticket.id(), token, verified.rawSha256()) != 1) {
                    if (mapper.isCancelled(ticket.id())) {
                        throw new BusinessException(HttpStatus.CONFLICT, "UPLOAD_CANCELLED", "上传已取消");
                    }
                    throw new BusinessException(HttpStatus.CONFLICT, "UPLOAD_LEASE_LOST", "核验租约已失效");
                }
                var object = mapper.object(owner, verified.rawSha256());
                boolean newObject = object == null;
                if (newObject) {
                    mapper.addObject(ticket.id(), owner, verified.rawSha256(), bytes);
                    object = mapper.object(owner, verified.rawSha256());
                }
                if (object.byteSize() != bytes) {
                    throw new BusinessException(HttpStatus.CONFLICT, "SOURCE_HASH_CONFLICT", "原文摘要冲突");
                }

                if (mapper.objectDeleting(object.id())) {
                    // 即使查找与删除标记之间遇到竞态，也转入本次上传的独立对象代次。
                    mapper.addObject(ticket.id(), owner, verified.rawSha256(), bytes);
                    object = mapper.object(owner, verified.rawSha256());
                    if (object == null || mapper.objectDeleting(object.id())) {
                        throw new IllegalStateException("SOURCE_OBJECT_GENERATION_UNAVAILABLE");
                    }
                    newObject = true;
                }

                var version = mapper.canonical(object.id(), format.mediaType());
                if (version != null && !"active".equals(mapper.lockLifecycle(version.sourceId()))) {
                    // 删除中的来源永不复活；用本次新上传的原件建立新的内容代次。
                    // 旧对象和旧索引继续由删除任务异步回收，不阻塞用户重新导入。
                    mapper.addObject(ticket.id(), owner, verified.rawSha256(), bytes);
                    object = mapper.object(owner, verified.rawSha256());
                    if (object == null || mapper.objectDeleting(object.id())) {
                        throw new IllegalStateException("SOURCE_OBJECT_GENERATION_UNAVAILABLE");
                    }
                    newObject = true;
                    version = null;
                }
                boolean reused = version != null;
                if (!reused) {
                    String source = UUID.randomUUID().toString();
                    String versionId = UUID.randomUUID().toString();
                    mapper.addSource(source, owner, ticket.originalName());
                    mapper.addVersion(versionId, source, object.id(), format.mediaType(), format.format());
                    mapper.admit(object.id(), format.mediaType(), versionId);
                    version = mapper.canonical(object.id(), format.mediaType());
                    mapper.queue(UUID.randomUUID().toString(), version.versionId(),
                            SourceProcessingClient.VERSION, textConfigHash());
                }
                mapper.link(collectionId, version.sourceId(), version.versionId());
                String jobId = mapper.initialJob(version.versionId());
                String path = "/api/v1/sources/" + version.sourcePublicId() + "/versions/"
                        + version.versionPublicId() + "/processing-jobs/" + jobId;
                var data = new Published(version.sourcePublicId(), version.versionPublicId(),
                        reused, new Processing(jobId, path));
                int httpStatus = reused ? 200 : 201;
                // 预留转用量、关联、任务和回执同事务。复用原件时释放冗余预留。
                if (mapper.settle(owner, bytes, newObject ? bytes : 0) != 1
                        || mapper.finish(ticket.id(), newObject ? "committed" : "cleaning",
                        httpStatus, json.writeValueAsString(data)) != 1) {
                    throw new IllegalStateException("UPLOAD_SETTLEMENT_FAILED");
                }
                return new Completion(httpStatus, data);
            });
        } finally {
            mapper.release(ticket.id(), token);
        }
    }

    private long lockPublication(String owner, String collection) {
        if (mapper.lockActiveOwner(owner) == null) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请重新登录");
        }
        mapper.lockUsage(owner);
        Long id = mapper.lockCollection(owner, collection);
        if (id == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "COLLECTION_NOT_FOUND", "集合不存在");
        }
        return id;
    }

    @Override
    public byte[] readProcessingInput(UUID job, int attempt, UUID token) {
        var work = mapper.processingInput(job.toString(), attempt, token.toString());
        if (work == null || work.byteSize() < 1 || work.byteSize() > SourceAcceptancePolicy.MAX_BYTES) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "PROCESSING_INPUT_REVOKED", "任务原件不可用");
        }
        return storage.read(UUID.fromString(work.uploadId()),
                stream -> stream.readNBytes(Math.toIntExact(work.byteSize()) + 1));
    }

    private String textConfigHash() {
        try {
            // 配置变化时更新处理器 profile；任务保存当时的指纹。
            byte[] config = "{\"blockCodePoints\":2000,\"maxCodePoints\":1000000,\"langchainCore\":\"0.3.84\"}"
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
            return java.util.HexFormat.of().formatHex(
                    java.security.MessageDigest.getInstance("SHA-256").digest(config));
        } catch (java.security.NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 unavailable", failure);
        }
    }

    @Override
    public UploadStatus uploadStatus(String owner, String collection, String upload) {
        var row = mapper.uploadView(owner, collection, upload);
        if (row == null) throw uploadNotFound();
        return toUploadStatus(row);
    }

    @Override
    public UploadStatus cancelUpload(String owner, String collection, String upload) {
        return tx.execute(status -> {
            if (mapper.lockActiveOwner(owner) == null) {
                throw new BusinessException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请重新登录");
            }
            mapper.ensureUsage(owner);
            mapper.lockUsage(owner);
            if (mapper.lockOwnedCollectionForCancellation(owner, collection) == null) {
                throw new BusinessException(HttpStatus.NOT_FOUND, "UPLOAD_NOT_FOUND", "上传登记不存在");
            }
            SourceMapper.Ticket ticket = mapper.ticket(owner, collection, upload);
            if (ticket == null) {
                throw new BusinessException(HttpStatus.NOT_FOUND, "UPLOAD_NOT_FOUND", "上传登记不存在");
            }
            if (ticket.publishedResponse() != null || ticket.publishedHttpStatus() != null) {
                throw new BusinessException(HttpStatus.CONFLICT, "UPLOAD_ALREADY_COMMITTED", "上传已完成，不能取消");
            }
            if (!ticket.cancelled() && mapper.cancelUpload(ticket.id(), owner, collection) != 1
                    && !mapper.isCancelled(ticket.id())) {
                throw new BusinessException(HttpStatus.CONFLICT, "UPLOAD_NOT_CANCELLABLE", "上传登记当前不能取消");
            }
            var current = mapper.uploadView(owner, collection, upload);
            if (current == null) throw uploadNotFound();
            return toUploadStatus(current);
        });
    }

    private BusinessException uploadNotFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "UPLOAD_NOT_FOUND", "上传登记不存在");
    }

    private UploadStatus toUploadStatus(SourceMapper.UploadView row) {
        Published data = row.publishedResponse() == null ? null
                : json.readValue(row.publishedResponse(), Published.class);
        String state = row.cancelled() ? "cancelled" : data != null ? "committed" : row.state();
        boolean slotReleased = row.cancelled()
                || !("receiving".equals(row.state()) || "sealed".equals(row.state()));
        return new UploadStatus(state, row.expiresAt().toInstant(ZoneOffset.UTC),
                row.confirmBy().toInstant(ZoneOffset.UTC), data, slotReleased, row.cleanupState(),
                row.updatedAt().toInstant(ZoneOffset.UTC));
    }

    @Override
    public JobStatus jobStatus(String owner, String source, String version, String job) {
        var row = requireContent(mapper.job(owner, source, version, job));
        return new JobStatus(row.jobId(), row.state(), row.attempt(), row.failureCode(),
                row.retryable(), row.resultId(), row.updatedAt().toInstant(ZoneOffset.UTC));
    }

    @Override
    public Text text(String owner, String source, String version) {
        return tx.execute(status -> {
            // Serialize body assembly with revocation; later reads cannot reuse an old head.
            requireContent(mapper.lockReadable(owner, source));
            var head = requireContent(mapper.textHead(owner, source, version));
            if (head.revision() == null) {
                throw new BusinessException(HttpStatus.CONFLICT, "SOURCE_NOT_READABLE", "正文尚未就绪");
            }
            // 固定解析版本后按块序读取，活动指针变化时也不会拼接两个版本。
            return new Text(source, version, head.revision(),
                    String.join("", mapper.bodies(head.revision())));
        });
    }

    @Override
    public Retry retry(String owner, String source, String version, String job) {
        return tx.execute(status -> {
            if (mapper.lockActiveOwner(owner) == null) {
                throw new BusinessException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请重新登录");
            }
            requireContent(mapper.lockReadable(owner, source));
            var row = requireContent(mapper.job(owner, source, version, job));
            if (!"failed".equals(row.state()) || !row.retryable()) {
                throw new BusinessException(HttpStatus.CONFLICT, "JOB_NOT_RETRYABLE", "任务不可重试");
            }
            String id = mapper.nextRetry(row.id());
            if (id == null) {
                id = UUID.randomUUID().toString();
                mapper.retry(id, row.id(), row.versionId(), row.processorVersion(), row.configHash());
            }
            return new Retry(id, job);
        });
    }

    private <T> T requireContent(T row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "CONTENT_NOT_FOUND", "资料或任务不存在");
        }
        return row;
    }

    @Override
    public SourcePage listSources(String owner, String collection, int limit, String cursor) {
        if (limit < 1 || limit > 50) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "每页数量须为1至50");
        }
        // 游标不授予读取权，空集合和别人的集合也必须区分为 200/404。
        if (mapper.ownedCollection(owner, collection) == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "COLLECTION_NOT_FOUND", "集合不存在");
        }
        var position = cursors.decode(cursor, owner, collection, limit);
        var rows = mapper.listSources(owner, collection,
                position == null ? null : position.linkedAt(),
                position == null ? null : position.linkId(), limit + 1);
        boolean more = rows.size() > limit;
        var page = rows.subList(0, Math.min(rows.size(), limit));
        var items = page.stream().map(row -> new SourceItem("source", row.linkId(),
                new SourceSummary(row.sourceId(), row.title(), "file", row.mediaType(), row.format(),
                        row.byteSize(), row.createdAt().toInstant(ZoneOffset.UTC), null, null,
                        row.parsingRevisionId() != null, mapper.searchable(row.sourceVersionId()), false, true),
                row.linkedAt().toInstant(ZoneOffset.UTC), row.sourceVersionId(), row.linkVersion())).toList();
        String next = null;
        if (more) {
            var last = page.getLast();
            next = cursors.encode(owner, collection, limit,
                    new SourceListCursor.Position(last.linkedAt(), last.linkId()));
        }
        return new SourcePage(items, next);
    }
}
