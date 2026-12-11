package com.example.learnweave.content.service.impl;

import com.example.learnweave.common.BusinessException;
import com.example.learnweave.content.mapper.SourceMapper;
import com.example.learnweave.content.mapper.SourceMapper.UploadTicket;
import com.example.learnweave.content.storage.SourceProcessingClient;
import com.example.learnweave.content.service.SourceImportService;
import com.example.learnweave.content.storage.SourceFileStorage;
import org.springframework.http.MediaType;
import com.example.learnweave.platform.PlatformConfigService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.Objects;
import java.util.List;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

@Service
public class SourceImportServiceImpl implements SourceImportService {
    private static final long QUOTA_BYTES = 200L * 1024 * 1024;
    private final SourceMapper mapper;
    private final SourceAcceptancePolicy policy;
    private final SourceFileStorage storage;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final SourceListCursor cursors;
    private final PlatformConfigService platformConfig;

    private record Reservation(UploadTicket ticket, boolean replayed) {}

    public SourceImportServiceImpl(SourceMapper mapper, SourceAcceptancePolicy policy,
                                   SourceFileStorage storage, PlatformTransactionManager manager,
                                   ObjectMapper json, SourceListCursor cursors, PlatformConfigService platformConfig) {
        this.mapper = mapper;
        this.policy = policy;
        this.storage = storage;
        this.tx = new TransactionTemplate(manager);
        this.json = json;
        this.cursors = cursors;
        this.platformConfig = platformConfig;
    }

    @Override
    public Preparation prepare(String owner, String collection, String key, String fileName, long bytes) {
        return prepare(owner, collection, key, fileName, bytes, false);
    }

    @Override
    public Preparation prepare(String owner, String collection, String key, String fileName, long bytes,
                               boolean externalProcessingConsent) {
        if (!key.matches("[!-~]{16,128}")) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY", "请求键格式无效");
        }
        var activeConfig = platformConfig.effective();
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
                policy.validateDeclaration(fileName, bytes, platformConfig.version(existing.configVersion()));
                if (fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")
                        && existing.externalProcessingConsent()!=externalProcessingConsent)
                    throw new BusinessException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","外部处理授权与原上传登记不一致");
                return new Reservation(existing, true);
            }
            policy.validateDeclaration(fileName, bytes, activeConfig);
            boolean pdf = fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".pdf");
            if (pdf && !externalProcessingConsent) throw new BusinessException(HttpStatus.BAD_REQUEST,
                    "EXTERNAL_PROCESSING_CONSENT_REQUIRED","使用MinerU公共API前须确认PDF将发送至服务商处理");
            if (!pdf && externalProcessingConsent) throw new BusinessException(HttpStatus.BAD_REQUEST,
                    "INVALID_EXTERNAL_PROCESSING_CONSENT","外部处理授权仅适用于PDF");
            if (usage.usedBytes() + usage.reservedBytes() + usage.usedArtifactBytes()
                    + usage.reservedArtifactBytes() + bytes > QUOTA_BYTES) {
                throw new BusinessException(HttpStatus.CONFLICT, "STORAGE_QUOTA_EXCEEDED", "资料空间不足");
            }
            if (mapper.pendingCount(owner) >= 2) {
                throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS, "UPLOAD_LIMIT", "请先处理已有上传");
            }
            var expires = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS).plusMinutes(5);
            var ticket = new UploadTicket(UUID.randomUUID().toString(), fileName, bytes, activeConfig.version(),
                    expires, expires.plusMinutes(5), false,externalProcessingConsent);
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
            var config = platformConfig.version(ticket.configVersion());
            var format = policy.validateDeclaration(ticket.originalName(), bytes, config);
            if ("pdf".equals(format.format())&&!ticket.externalProcessingConsent()) throw new BusinessException(
                    HttpStatus.CONFLICT,"EXTERNAL_PROCESSING_CONSENT_REQUIRED","PDF外部处理授权缺失");
            var verified = storage.read(uploadId, stream -> policy.inspect(stream, bytes, format, config));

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
                    String processor = "pdf".equals(format.format()) ? "mineru-public-api-v2" : SourceProcessingClient.VERSION;
                    String configHash = "pdf".equals(format.format())
                            ? pdfConfigHash(platformConfig.version(ticket.configVersion())) : textConfigHash();
                    mapper.queue(UUID.randomUUID().toString(), version.versionId(), processor, configHash);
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
        var config = work == null ? null : platformConfig.version(work.configVersion());
        long maxBytes = work == null ? 0 : ("application/pdf".equals(work.mediaType())
                ? config.pdfMaxFileBytes() : config.textMaxFileBytes());
        if (work == null || ("application/pdf".equals(work.mediaType())&&!work.externalProcessingConsent())
                || work.byteSize() < 1 || work.byteSize() > maxBytes
                || work.byteSize() > SourceAcceptancePolicy.MAX_BYTES) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "PROCESSING_INPUT_REVOKED", "任务原件不可用");
        }
        return storage.read(UUID.fromString(work.uploadId()),
                stream -> stream.readNBytes(Math.toIntExact(work.byteSize()) + 1));
    }

    @Override
    public ProcessingConfiguration processingConfiguration(UUID job, int attempt, UUID token) {
        var work = mapper.processingInput(job.toString(), attempt, token.toString());
        // 文本任务不能借助其有效租约读取 PDF 供应商密钥。
        if (work == null || !"application/pdf".equals(work.mediaType()) || !work.externalProcessingConsent() || work.configVersion() < 1) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "PROCESSING_INPUT_REVOKED", "任务配置不可用");
        }
        var config = platformConfig.version(work.configVersion());
        if (!config.mineruKeyConfigured()) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "MINERU_NOT_CONFIGURED", "解析凭据尚未配置");
        }
        return new ProcessingConfiguration(config.version(), config.mineruModelVersion(),
                config.pdfLimits(), platformConfig.mineruApiKey(config.version()));
    }

    @Override
    public byte[] readPdfProcessingInput(UUID job, int attempt, UUID token) {
        var work = mapper.pdfProcessingInput(job.toString(), attempt, token.toString());
        if (work == null || !work.externalProcessingConsent() || work.byteSize() < 1
                || work.byteSize() > SourceAcceptancePolicy.MAX_BYTES) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "PROCESSING_INPUT_REVOKED", "PDF任务原件不可用");
        }
        var config = platformConfig.version(work.configVersion());
        if (work.byteSize() > config.pdfMaxFileBytes()) throw new BusinessException(HttpStatus.NOT_FOUND,
                "PROCESSING_INPUT_REVOKED", "PDF任务原件不可用");
        return storage.read(UUID.fromString(work.uploadId()),
                stream -> stream.readNBytes(Math.toIntExact(work.byteSize()) + 1));
    }

    @Override
    public ProcessingConfiguration pdfProcessingConfiguration(UUID job, int attempt) {
        var work = mapper.dispatchedPdfInput(job.toString(), attempt);
        if (work == null || !work.externalProcessingConsent()) throw new BusinessException(HttpStatus.NOT_FOUND,
                "PROCESSING_INPUT_REVOKED", "PDF任务配置不可用");
        var config = platformConfig.version(work.configVersion());
        if (!config.mineruKeyConfigured()) throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,
                "MINERU_NOT_CONFIGURED", "解析凭据尚未配置");
        return new ProcessingConfiguration(config.version(), config.mineruModelVersion(),
                config.pdfLimits(), platformConfig.mineruApiKey(config.version()));
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public void acceptPdfCandidate(UUID job, int attempt, UUID token, tools.jackson.databind.JsonNode candidate) {
        var work = mapper.dispatchedPdfInput(job.toString(), attempt);
        if (work == null || !work.externalProcessingConsent()) throw new BusinessException(HttpStatus.NOT_FOUND,
                "PROCESSING_INPUT_REVOKED", "PDF任务已失效");
        if (mapper.lockReadable(work.owner(), work.sourcePublicId()) == null) throw new BusinessException(
                HttpStatus.NOT_FOUND, "PROCESSING_INPUT_REVOKED", "PDF任务已失效");
        byte[] actualHash;
        try { actualHash = MessageDigest.getInstance("SHA-256").digest(token.toString().getBytes(StandardCharsets.UTF_8)); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
        if (!MessageDigest.isEqual(actualHash, work.resultTokenHash())) throw new BusinessException(
                HttpStatus.NOT_FOUND, "PROCESSING_INPUT_REVOKED", "PDF任务已失效");
        var limits = platformConfig.version(work.configVersion()).pdfLimits();
        if (candidate == null || !candidate.isObject() || candidate.size() != 11
                || !"source-processing-2".equals(candidate.path("schemaVersion").asText())
                || !work.jobPublic().equals(candidate.path("jobId").asText())
                || !work.versionPublic().equals(candidate.path("sourceVersionId").asText())
                || attempt != candidate.path("attempt").asInt(-1)
                || work.configVersion() != candidate.path("configVersion").asLong(-1)
                || !work.configHash().equals(candidate.path("configHash").asText())
                || !work.digest().equalsIgnoreCase(candidate.path("inputHash").asText())) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_RESULT", "PDF解析候选与任务快照不匹配");
        }
        int pageCount = candidate.path("pageCount").asInt(-1);
        var pages = candidate.path("pages");
        var blocks = candidate.path("blocks");
        var artifacts = candidate.path("artifacts");
        if (pageCount < 1 || pageCount > limits.maxPages() || !pages.isArray()
                || pages.size() != pageCount || !blocks.isArray() || blocks.isEmpty()
                || blocks.size() > limits.maxBlocks() || !artifacts.isArray()
                || artifacts.size() > limits.maxImages()) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_PDF_COVERAGE", "PDF解析覆盖或资源超限");
        }
        for (int index = 0; index < pageCount; index++) {
            var page = pages.get(index);
            if (page.path("pageNumber").asInt(-1) != index + 1
                    || !"pending".equals(page.path("reviewStatus").asText())) {
                throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_PDF_COVERAGE", "页面状态无效");
            }
        }
        long textCodePoints = 0;
        int previousPage = 1;
        for (int ordinal = 0; ordinal < blocks.size(); ordinal++) {
            var block = blocks.get(ordinal);
            var locator = block.path("locator");
            var text = block.path("text");
            int blockPage = locator.path("pageNumber").asInt(-1);
            int start = locator.path("startCodePoint").asInt(-1);
            int end = locator.path("endCodePoint").asInt(-1);
            int length = text.isTextual() ? text.asText().codePointCount(0, text.asText().length()) : -1;
            if (!block.path("blockId").asText().equals("block-" + ordinal)
                    || block.path("ordinal").asInt(-1) != ordinal
                    || !"pageRegion".equals(locator.path("kind").asText())
                    || blockPage < previousPage || blockPage > pageCount || start != textCodePoints
                    || end != start + length || length < 0) {
                throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_PDF_BLOCK", "PDF块定位无效");
            }
            textCodePoints = end;
            previousPage = blockPage;
        }
        if (textCodePoints > limits.maxTextCodePoints()) throw new BusinessException(
                HttpStatus.UNPROCESSABLE_ENTITY, "PDF_RESOURCE_LIMIT", "PDF正文超过配置限制");
        String serialized = json.writeValueAsString(candidate);
        String candidateHash = sha256(serialized);
        mapper.savePdfCandidate(work.id(), attempt, work.digest(), work.configHash(), work.configVersion(),
                serialized, candidateHash);
        for (int page = 1; page <= pageCount; page++) mapper.insertPdfPage(work.id(), page);
    }

    @Override
    public void acceptPdfArtifact(UUID job, int attempt, UUID token, UUID artifactId,
            String mediaType, int page, int width, int height, String suppliedHash, byte[] bytes) {
        var work = mapper.pdfProcessingInput(job.toString(), attempt, token.toString());
        if (work == null || !work.externalProcessingConsent()) throw new BusinessException(HttpStatus.NOT_FOUND,
                "PROCESSING_INPUT_REVOKED", "PDF任务已失效");
        var limits = platformConfig.version(work.configVersion()).pdfLimits();
        String normalizedType = mediaType == null ? "" : mediaType.split(";", 2)[0].trim().toLowerCase(java.util.Locale.ROOT);
        if (!("image/png".equals(normalizedType) || "image/jpeg".equals(normalizedType))
                || page < 1 || width < 1 || height < 1 || (long) width * height > limits.maxImagePixels()
                || bytes == null || bytes.length < 1 || bytes.length > limits.maxImageBytes()
                || suppliedHash == null || !suppliedHash.matches("[0-9a-f]{64}")
                || !java.util.HexFormat.of().formatHex(sha256Bytes(bytes)).equals(suppliedHash)) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_PDF_ARTIFACT", "派生图片无效或超过限制");
        }
        var candidate = mapper.pdfCandidateForJob(work.owner(), job.toString());
        if (candidate == null) throw new BusinessException(HttpStatus.NOT_FOUND,
                "PROCESSING_INPUT_REVOKED", "PDF校对候选不可用");
        var artifacts = json.readTree(candidate.get("candidate_json").toString()).path("artifacts");
        var expected = artifacts.isArray() ? java.util.stream.StreamSupport.stream(artifacts.spliterator(), false)
                .filter(value -> artifactId.toString().equals(value.path("artifactId").asText()))
                .findFirst().orElse(null) : null;
        if (expected == null || expected.path("pageNumber").asInt(-1) != page
                || expected.path("width").asInt(-1) != width || expected.path("height").asInt(-1) != height
                || expected.path("byteSize").asLong(-1) != bytes.length
                || !expected.path("sha256").asText().equals(suppliedHash)
                || !expected.path("mediaType").asText().equals(normalizedType)) {
            throw new BusinessException(HttpStatus.CONFLICT, "PDF_ARTIFACT_CONFLICT", "派生图片与解析候选不匹配");
        }
        String digest = java.util.HexFormat.of().formatHex(sha256Bytes(bytes));
        var existing = mapper.pdfArtifact(work.id(), artifactId.toString());
        if (existing != null && (!digest.equalsIgnoreCase(Objects.toString(existing.get("sha256"), ""))
                || ((Number) existing.get("byte_size")).longValue() != bytes.length)) {
            throw new BusinessException(HttpStatus.CONFLICT, "PDF_ARTIFACT_CONFLICT", "派生图片内容冲突");
        }
        if (existing == null) {
            tx.executeWithoutResult(status -> {
                if (mapper.lockReadable(work.owner(), work.sourcePublicId()) == null) throw new BusinessException(
                        HttpStatus.NOT_FOUND, "PROCESSING_INPUT_REVOKED", "PDF任务已失效");
                mapper.ensureUsage(work.owner());
                mapper.lockUsage(work.owner());
                var existingInTx = mapper.pdfArtifact(work.id(), artifactId.toString());
                if (existingInTx == null) {
                    if (mapper.reservePdfArtifactBytes(work.owner(), bytes.length, QUOTA_BYTES) != 1) {
                        throw new BusinessException(HttpStatus.PAYLOAD_TOO_LARGE,
                                "PDF_STORAGE_QUOTA_EXCEEDED", "图片及表格派生资源超过个人存储额度");
                    }
                    mapper.insertPdfArtifact(work.id(), artifactId.toString(), page,
                            normalizedType, bytes.length, width, height, digest);
                }
            });
        }
        MediaType type = MediaType.parseMediaType(normalizedType);
        storage.putArtifact(UUID.fromString(work.uploadId()), job, artifactId, bytes, type);
        if (existing == null || !"available".equals(existing.get("state"))) {
            tx.executeWithoutResult(status -> {
                if (mapper.lockReadable(work.owner(), work.sourcePublicId()) == null) throw new BusinessException(
                        HttpStatus.NOT_FOUND, "PROCESSING_INPUT_REVOKED", "PDF任务已失效");
                mapper.lockUsage(work.owner());
                if (mapper.activatePdfArtifact(work.id(), artifactId.toString()) == 1
                        && mapper.settlePdfArtifactBytes(work.owner(), bytes.length) != 1) {
                    throw new IllegalStateException("PDF_ARTIFACT_ACCOUNTING_FAILED");
                }
            });
        }
    }

    private String sha256(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    private byte[] sha256Bytes(byte[] value) {
        try { return MessageDigest.getInstance("SHA-256").digest(value); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    @Override
    public void failPdfTask(UUID job, int attempt, UUID token, tools.jackson.databind.JsonNode body) {
        var work = mapper.pdfProcessingInput(job.toString(), attempt, token.toString());
        String code = body == null ? "PDF_PROCESSING_FAILED" : body.path("failureCode").asText("");
        if (work == null || !code.matches("[A-Z0-9_]{1,64}")) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "PROCESSING_INPUT_REVOKED", "PDF任务已失效");
        }
        mapper.failPdfReview(work.id(), token.toString(), code);
    }

    @Override
    public PdfReview pdfReview(String owner,String source,String version,String job) {
        var candidate=mapper.pdfCandidate(owner,source,version,job);
        if(candidate==null) throw new BusinessException(HttpStatus.NOT_FOUND,"CONTENT_NOT_FOUND","校对任务不存在或不可访问");
        var jsonCandidate=json.readTree(candidate.get("candidate_json").toString());
        int expectedArtifacts=jsonCandidate.path("artifacts").size();
        if(mapper.pdfArtifactsReady(((Number)candidate.get("job_id")).longValue())!=expectedArtifacts)
            throw new BusinessException(HttpStatus.CONFLICT,"PDF_ARTIFACTS_PENDING","图片资源仍在保存");
        return new PdfReview(source,version,job,((Number)candidate.get("review_version")).longValue(),
                jsonCandidate,mapper.pdfPages(((Number)candidate.get("job_id")).longValue()));
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public PdfReview updatePdfPage(String owner,String source,String version,String job,PdfPageChange change) {
        var sourceId=mapper.lockReadable(owner,source);
        var candidate=mapper.pdfCandidate(owner,source,version,job);
        if(sourceId==null||candidate==null) throw new BusinessException(HttpStatus.NOT_FOUND,"CONTENT_NOT_FOUND","校对任务不存在或不可访问");
        long jobId=((Number)candidate.get("job_id")).longValue();
        if(!java.util.Objects.equals(mapper.lockPdfReview(jobId,change.expectedVersion()),change.expectedVersion()))
            throw new BusinessException(HttpStatus.CONFLICT,"PDF_REVIEW_VERSION_CONFLICT","校对内容已变化，请刷新后重试");
        if(!"confirmed".equals(change.reviewStatus())&&!"skipped".equals(change.reviewStatus()))
            throw new BusinessException(HttpStatus.BAD_REQUEST,"INVALID_PDF_REVIEW","页面状态无效");
        var root=json.readTree(candidate.get("candidate_json").toString());
        int page=change.pageNumber();
        if(page<1||page>root.path("pageCount").asInt()) throw new BusinessException(HttpStatus.NOT_FOUND,"PDF_PAGE_NOT_FOUND","页面不存在");
        var pageNode=root.path("pages").get(page-1);
        if(!"pending".equals(pageNode.path("reviewStatus").asText())) throw new BusinessException(
                HttpStatus.CONFLICT,"PDF_PAGE_ALREADY_REVIEWED","页面已校对，请刷新后查看");
        int edits=0;
        for(var edit:change.blockEdits()) {
            String blockId=edit.path("blockId").asText();
            var block=java.util.stream.StreamSupport.stream(root.path("blocks").spliterator(),false)
                    .filter(value->blockId.equals(value.path("blockId").asText())).findFirst().orElse(null);
            if(block==null||block.path("locator").path("pageNumber").asInt()!=page) throw new BusinessException(
                    HttpStatus.BAD_REQUEST,"INVALID_PDF_REVIEW","编辑块与页面不匹配");
            if(edit.has("text")) {
                if(("table".equals(block.path("kind").asText())
                        && !"needs_review".equals(block.path("table").path("structureStatus").asText()))
                        ||edit.path("text").asText().codePointCount(0,edit.path("text").asText().length())>100_000)
                    throw new BusinessException(HttpStatus.BAD_REQUEST,"INVALID_PDF_REVIEW","文本块编辑无效");
                ((tools.jackson.databind.node.ObjectNode)block).put("text",edit.path("text").asText());
            }
            if(edit.has("cells")) {
                if(!"table".equals(block.path("kind").asText())) throw new BusinessException(HttpStatus.BAD_REQUEST,"INVALID_PDF_REVIEW","单元格只能用于表格块");
                var cells=block.path("table").path("cells");var seen=new java.util.HashSet<String>();
                for(var cellEdit:edit.path("cells")) {
                    int row=cellEdit.path("row").asInt(-1),column=cellEdit.path("column").asInt(-1);
                    String key=row+":"+column;
                    if(row<0||column<0||!cellEdit.path("text").isTextual()||!seen.add(key)) throw new BusinessException(
                            HttpStatus.BAD_REQUEST,"INVALID_PDF_REVIEW","表格单元格编辑无效");
                    var cell=java.util.stream.StreamSupport.stream(cells.spliterator(),false)
                            .filter(value->value.path("row").asInt(-1)==row&&value.path("column").asInt(-1)==column)
                            .findFirst().orElse(null);
                    if(cell==null) throw new BusinessException(HttpStatus.BAD_REQUEST,"INVALID_PDF_REVIEW","表格单元格不存在");
                    ((tools.jackson.databind.node.ObjectNode)cell).put("text",cellEdit.path("text").asText());
                }
                var text=new StringBuilder();var table=block.path("table");
                for(int row=0;row<table.path("rowCount").asInt();row++) {
                    if(row>0)text.append('\n');
                    boolean first=true;
                    for(var cell:cells) if(cell.path("row").asInt()==row) {
                        if(!first)text.append('\t');first=false;text.append(cell.path("text").asText());
                    }
                }
                ((tools.jackson.databind.node.ObjectNode)block).put("text",text.toString());
            }
            edits++;
        }
        if(edits!=change.blockEdits().size()) throw new BusinessException(HttpStatus.BAD_REQUEST,"INVALID_PDF_REVIEW","校对编辑无效");
        int offset=0;
        for(var block:root.path("blocks")) {
            String value=block.path("text").asText();int length=value.codePointCount(0,value.length());
            var locator=(tools.jackson.databind.node.ObjectNode)block.path("locator");
            locator.put("startCodePoint",offset);locator.put("endCodePoint",offset+length);offset+=length;
        }
        ((tools.jackson.databind.node.ObjectNode)pageNode).put("reviewStatus",change.reviewStatus());
        String serialized=json.writeValueAsString(root);
        if(mapper.reviewedPdfPage(jobId,page,change.expectedVersion(),serialized,change.reviewStatus())<=0)
            throw new BusinessException(HttpStatus.CONFLICT,"PDF_REVIEW_VERSION_CONFLICT","校对内容已变化，请刷新后重试");
        return pdfReview(owner,source,version,job);
    }

    @Override
    public String publishPdfReview(String owner,String source,String version,String job,long expectedVersion) {
        return tx.execute(status->{
            if(mapper.lockActiveOwner(owner)==null) throw new BusinessException(HttpStatus.UNAUTHORIZED,"AUTH_REQUIRED","请重新登录");
            Long sourceId=mapper.lockReadable(owner,source);
            var candidate=mapper.pdfCandidate(owner,source,version,job);
            if(sourceId==null||candidate==null) throw new BusinessException(HttpStatus.NOT_FOUND,"CONTENT_NOT_FOUND","校对任务不存在或不可访问");
            long jobId=((Number)candidate.get("job_id")).longValue();
            if(!java.util.Objects.equals(mapper.lockPdfReview(jobId,expectedVersion),expectedVersion)) throw new BusinessException(HttpStatus.CONFLICT,"PDF_REVIEW_VERSION_CONFLICT","校对内容已变化，请刷新后重试");
            var pages=mapper.pdfPages(jobId);
            if(pages.isEmpty()||pages.stream().anyMatch(page->"pending".equals(page.get("review_status"))))
                throw new BusinessException(HttpStatus.CONFLICT,"PDF_REVIEW_INCOMPLETE","请先确认或跳过每一页");
            var root=json.readTree(candidate.get("candidate_json").toString());
            int expectedArtifacts=root.path("artifacts").size();
            if(mapper.pdfArtifactsReady(jobId)!=expectedArtifacts) throw new BusinessException(HttpStatus.CONFLICT,"PDF_ARTIFACTS_PENDING","派生图片尚未核验");
            var pageStatuses=new java.util.HashMap<Integer,String>();
            for(var page:pages)pageStatuses.put(((Number)page.get("page_number")).intValue(),Objects.toString(page.get("review_status"),""));
            String revision=UUID.randomUUID().toString();mapper.publishPdfRevision(revision,((Number)candidate.get("version_id")).longValue(),jobId);
            int ordinal=0,offset=0;boolean hasIndexableText=false;
            for(var block:root.path("blocks")) {
                int page=block.path("locator").path("pageNumber").asInt();
                if(!"confirmed".equals(pageStatuses.get(page)))continue;
                String body=block.path("text").asText();int length=body.codePointCount(0,body.length());
                int start=offset,end=offset+length;offset=end;hasIndexableText|=!body.isBlank();
                var locator=(tools.jackson.databind.node.ObjectNode)json.readTree(block.path("locator").toString());
                locator.put("startCodePoint",start);locator.put("endCodePoint",end);
                var payload=block.has("image")?block.path("image"):block.has("table")?block.path("table"):block;
                mapper.pdfBlock(revision,block.path("blockId").asText(),block.path("kind").asText(),ordinal++,start,end,body,
                        json.writeValueAsString(locator),json.writeValueAsString(payload));
                if(block.has("image"))mapper.linkPdfArtifact(revision,block.path("blockId").asText(),block.path("image").path("artifactId").asText(),"image");
                if(block.has("table")&&!block.path("table").path("previewArtifactId").isNull())
                    mapper.linkPdfArtifact(revision,block.path("blockId").asText(),block.path("table").path("previewArtifactId").asText(),"table_preview");
            }
            if(ordinal==0) throw new BusinessException(HttpStatus.CONFLICT,"PDF_REVIEW_EMPTY","没有确认可发布的解析内容");
            mapper.activate(((Number)candidate.get("version_id")).longValue(),revision);
            if(hasIndexableText)mapper.indexRequest(revision);
            if(mapper.succeedPdf(jobId)!=1)throw new BusinessException(HttpStatus.CONFLICT,"PDF_TASK_STATE_CONFLICT","PDF任务已变化");
            return revision;
        });
    }

    @Override
    public byte[] readPdfArtifact(String owner,String source,String version,String job,String artifact) {
        var candidate=mapper.pdfCandidate(owner,source,version,job);
        var row=candidate==null?mapper.publishedPdfArtifact(owner,source,version,artifact)
                :mapper.pdfArtifact(((Number)candidate.get("job_id")).longValue(),artifact);
        if(row==null||(candidate!=null&&!("available".equals(row.get("state")))))
            throw new BusinessException(HttpStatus.NOT_FOUND,"CONTENT_NOT_FOUND","图片不存在或不可访问");
        String uploadId=candidate==null?Objects.toString(row.get("upload_id")):
                Objects.toString(candidate.get("upload_id"));
        String jobId=candidate==null?Objects.toString(row.get("job_public")):job;
        return storage.readArtifact(UUID.fromString(uploadId),UUID.fromString(jobId),UUID.fromString(artifact),stream->{
            byte[] bytes=stream.readNBytes(Math.toIntExact(((Number)row.get("byte_size")).longValue())+1);
            if(bytes.length!=((Number)row.get("byte_size")).longValue()||!HexFormat.of().formatHex(sha256Bytes(bytes)).equalsIgnoreCase(Objects.toString(row.get("sha256"),"")))
                throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,"SOURCE_STORAGE_UNAVAILABLE","派生图片校验失败");
            return bytes;
        });
    }

    private String textConfigHash() {
        try {
            // 配置变化时更新处理器 profile；任务保存当时的指纹。
            byte[] config = "{\"blockCodePoints\":2000,\"maxCodePoints\":1000000,\"langchainCore\":\"1.9.0\"}"
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
            return java.util.HexFormat.of().formatHex(
                    java.security.MessageDigest.getInstance("SHA-256").digest(config));
        } catch (java.security.NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 unavailable", failure);
        }
    }

    private String pdfConfigHash(PlatformConfigService.Snapshot snapshot) {
        try {
            var value = json.createObjectNode().put("schemaVersion", "source-processing-2")
                    .put("configVersion", snapshot.version()).put("mineruModelVersion", snapshot.mineruModelVersion());
            value.set("limits", json.valueToTree(snapshot.pdfLimits()));
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(json.writeValueAsBytes(value)));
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
            var blocks=mapper.revisionBlocks(head.revision());
            return new Text(source, version, head.revision(),
                    String.join("", blocks.stream().map(block->Objects.toString(block.get("body"),"")).toList()),
                    "pdf".equals(head.format())?blocks:List.of());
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
