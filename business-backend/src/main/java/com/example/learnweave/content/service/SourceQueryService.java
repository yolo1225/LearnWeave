package com.example.learnweave.content.service;

import com.example.learnweave.content.service.SourceImportService.SourceSummary;
import java.io.OutputStream;
import java.time.Instant;

/** M2 面向用户的只读来源能力，与上传和删除编排分开。 */
public interface SourceQueryService {
    record ProcessingStatus(String jobId, String state, Integer attempt, String failureCode,
                            Boolean retryable, String resultId, Instant updatedAt) {}
    record Detail(SourceSummary source, String sourceVersionId,
                  String activeParsingRevisionId, ProcessingStatus processing,
                  String indexing, com.example.learnweave.content.dto.SourceIndexStatus indexBuild) {
        public Detail(SourceSummary source,String sourceVersionId,String activeParsingRevisionId,ProcessingStatus processing,String indexing) {
            this(source,sourceVersionId,activeParsingRevisionId,processing,indexing,null);
        }
    }
    /** 下载计划是 Java 内部对象；uploadId 绝不能作为 HTTP JSON 返回。 */
    record DownloadPlan(String sourceId, String versionId, String uploadId, String fileName,
                        String mediaType, long byteSize, long epoch) {}

    Detail detail(String owner, String sourceId);
    DownloadPlan prepareOriginal(String owner, String sourceId, String versionId);
    void writeOriginal(DownloadPlan plan, String owner, OutputStream output);
}