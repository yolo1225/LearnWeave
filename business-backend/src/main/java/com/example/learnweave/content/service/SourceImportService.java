package com.example.learnweave.content.service;

import com.example.learnweave.content.storage.SourceFileStorage.UploadGrant;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface SourceImportService {
    // HTTP 层根据 replayed 选择 200 或 201，公开响应仅包含授权及其期限。
    record Prepared(String uploadId, Instant expiresAt, Instant confirmBy, UploadGrant upload) {}
    record Preparation(Prepared data, boolean replayed) {}
    Preparation prepare(String owner, String collection, String key, String fileName, long bytes);
    Preparation prepare(String owner, String collection, String key, String fileName, long bytes,
                        boolean externalProcessingConsent);
    // 回执随发布事务保存，可重放同一 HTTP 状态与数据。
    record Processing(String jobId, String statusUrl) {}
    record Published(String sourceId, String sourceVersionId, boolean reused, Processing processing) {}
    record Completion(int status, Published data) {}
    Completion complete(String owner, String collection, String upload);

    record UploadStatus(String state, Instant expiresAt, Instant confirmBy, Published result,
                        boolean slotReleased, String cleanupState, Instant updatedAt) {}
    record JobStatus(String jobId, String state, int attempt, String failureCode,
                     boolean retryable, String resultId, Instant updatedAt) {}
    record Text(String sourceId, String sourceVersionId, String parsingRevisionId, String text,
                List<java.util.Map<String,Object>> blocks) {
        public Text(String sourceId,String sourceVersionId,String parsingRevisionId,String text) {
            this(sourceId,sourceVersionId,parsingRevisionId,text,List.of());
        }
    }
    record Retry(String jobId, String retryOfJobId) {}

    // 原件可用性未在列表逐项 HEAD；null 表示未知，不能把解析可读性当作原件仍在。
    record SourceSummary(String sourceId, String title, String kind, String mediaType, String format,
                         long byteSize, Instant createdAt, Boolean originalAvailable,
                         Instant storageCheckedAt, boolean readable, boolean searchable,
                         boolean planningEligible, boolean isCurrentVersion) {}
    record SourceItem(String kind, String linkId, SourceSummary source, Instant linkedAt,
                      String selectedVersionId, long linkVersion) {}
    record SourcePage(List<SourceItem> items, String nextCursor) {
        public SourcePage { items = List.copyOf(items); }
    }
    SourcePage listSources(String owner, String collection, int limit, String cursor);

    UploadStatus uploadStatus(String owner, String collection, String upload);
    UploadStatus cancelUpload(String owner, String collection, String upload);
    JobStatus jobStatus(String owner, String source, String version, String job);
    Text text(String owner, String source, String version);
    Retry retry(String owner, String source, String version, String job);
    byte[] readProcessingInput(UUID job, int attempt, UUID token);
    byte[] readPdfProcessingInput(UUID job, int attempt, UUID token);

    record ProcessingConfiguration(long configVersion, String mineruModelVersion,
            com.example.learnweave.platform.PdfProcessingLimits limits, String mineruApiKey) {
        @Override public String toString() {
            return "ProcessingConfiguration[configVersion=" + configVersion + ", credentials=REDACTED]";
        }
    }
    ProcessingConfiguration processingConfiguration(UUID job, int attempt, UUID token);
    ProcessingConfiguration pdfProcessingConfiguration(UUID job, int attempt);
    void acceptPdfCandidate(UUID job, int attempt, UUID token, tools.jackson.databind.JsonNode candidate);
    void acceptPdfArtifact(UUID job, int attempt, UUID token, UUID artifactId,
                           String mediaType, int pageNumber, int width, int height,
                           String sha256, byte[] bytes);
    void failPdfTask(UUID job, int attempt, UUID token, tools.jackson.databind.JsonNode body);
    record PdfReview(String sourceId,String sourceVersionId,String jobId,long reviewVersion,
                     tools.jackson.databind.JsonNode candidate,List<java.util.Map<String,Object>> pages) {}
    record PdfPageChange(long expectedVersion,int pageNumber,String reviewStatus,
                         List<tools.jackson.databind.JsonNode> blockEdits) {}
    PdfReview pdfReview(String owner,String source,String version,String job);
    PdfReview updatePdfPage(String owner,String source,String version,String job,PdfPageChange change);
    String publishPdfReview(String owner,String source,String version,String job,long expectedVersion);
    byte[] readPdfArtifact(String owner,String source,String version,String job,String artifact);

}
