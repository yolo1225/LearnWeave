package com.example.learnweave.content.service.impl;

import com.example.learnweave.common.BusinessException;
import com.example.learnweave.content.mapper.SourceMapper;
import com.example.learnweave.content.service.SourceImportService.SourceSummary;
import com.example.learnweave.content.service.SourceQueryService;
import com.example.learnweave.content.storage.SourceFileStorage;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import java.io.OutputStream;
import java.time.ZoneOffset;
import java.util.UUID;

/** 先授权，再访问 OSS；绝不接受客户端提供的对象键。 */
@Service
public class SourceQueryServiceImpl implements SourceQueryService {
    @org.springframework.beans.factory.annotation.Autowired
    private com.example.learnweave.content.service.SourceIndexService indexes;
    private final SourceMapper mapper;
    private final SourceFileStorage storage;

    public SourceQueryServiceImpl(SourceMapper mapper, SourceFileStorage storage) {
        this.mapper = mapper;
        this.storage = storage;
    }

    @Override
    public Detail detail(String owner, String sourceId) {
        SourceMapper.SourceDetailRow row = mapper.sourceDetail(owner, sourceId);
        if (row == null) throw notFound();
        SourceSummary summary = new SourceSummary(row.sourceId(), row.title(), "file",
                row.mediaType(), row.format(), row.byteSize(),
                row.createdAt().toInstant(ZoneOffset.UTC),
                null, null, row.parsingRevisionId() != null, mapper.searchable(row.sourceVersionId()), false, true);
        ProcessingStatus processing = row.jobId() == null ? null
                : new ProcessingStatus(row.jobId(), row.jobState(), row.attempt(),
                row.failureCode(), row.retryable(), row.resultId(),
                row.jobUpdatedAt().toInstant(ZoneOffset.UTC));
        // 保留旧indexing字符串，附加可空的公开任务摘要。
        return new Detail(summary, row.sourceVersionId(), row.parsingRevisionId(),
                processing, row.parsingRevisionId()==null?"not_requested":
                        (indexes==null?"queued":indexes.status(owner,sourceId,row.sourceVersionId()).state()),
                row.parsingRevisionId()==null||indexes==null?null:indexes.status(owner,sourceId,row.sourceVersionId()));
    }

    @Override
    public DownloadPlan prepareOriginal(String owner, String sourceId, String versionId) {
        SourceMapper.OriginalRow row = mapper.original(owner, sourceId, versionId);
        if (row == null) throw notFound();
        long actualSize;
        try {
            actualSize = storage.headSize(UUID.fromString(row.uploadId()));
        } catch (BusinessException error) {
            // 正式来源缺失的对象不是“上传尚未完成”，对客户端统一报告存储不可用。
            if ("UPLOAD_NOT_READY".equals(error.getCode())) throw storageUnavailable();
            throw error;
        }
        if (actualSize != row.byteSize()) throw storageUnavailable();
        Long epoch = mapper.activeEpoch(owner, sourceId, versionId);
        if (epoch == null || epoch != row.epoch()) throw notFound();
        return new DownloadPlan(sourceId, versionId, row.uploadId(), row.originalName(),
                row.mediaType(), row.byteSize(), row.epoch());
    }

    @Override
    public void writeOriginal(DownloadPlan plan, String owner, OutputStream output) {
        Long epoch = mapper.activeEpoch(owner, plan.sourceId(), plan.versionId());
        if (epoch == null || epoch != plan.epoch()) throw notFound();
        storage.read(UUID.fromString(plan.uploadId()), input -> {
            // 再核对一次，避免授权检查期间已经提交来源撤销。
            Long current = mapper.activeEpoch(owner, plan.sourceId(), plan.versionId());
            if (current == null || current != plan.epoch()) throw notFound();
            long copied = input.transferTo(output);
            if (copied != plan.byteSize()) throw storageUnavailable();
            output.flush();
            return null;
        });
    }

    private BusinessException notFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "CONTENT_NOT_FOUND", "资料不存在或不可访问");
    }

    private BusinessException storageUnavailable() {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,
                "SOURCE_STORAGE_UNAVAILABLE", "来源原件暂不可用");
    }
}