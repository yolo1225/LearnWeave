package com.example.learnweave.content.controller;

import com.example.learnweave.common.ApiResponse;
import com.example.learnweave.common.BusinessException;
import com.example.learnweave.common.RequestIdFilter;
import com.example.learnweave.content.service.SourceImportService;
import com.example.learnweave.content.service.SourceDeletionService;
import com.example.learnweave.content.service.SourceQueryService;
import com.example.learnweave.identity.dto.IdentityResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import tools.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Source resource endpoints; business workflows remain in their own services. */
@RestController
@RequestMapping("/api/v1/sources/{sourceId}")
public class SourceController {
    private final SourceImportService service;
    private final SourceDeletionService deletions;
    private final SourceQueryService queries;

    public SourceController(SourceImportService service, SourceDeletionService deletions,
                            SourceQueryService queries) {
        this.service = service;
        this.deletions = deletions;
        this.queries = queries;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<SourceQueryService.Detail>> detail(
            @AuthenticationPrincipal IdentityResponse identity, @PathVariable UUID sourceId,
            HttpServletRequest request) {
        SourceRequestPolicy.requireQueryParameters(request);
        return respond(request, 200, queries.detail(owner(identity), sourceId.toString()));
    }

    @GetMapping("/versions/{versionId}/original")
    public ResponseEntity<StreamingResponseBody> original(
            @AuthenticationPrincipal IdentityResponse identity, @PathVariable UUID sourceId,
            @PathVariable UUID versionId, HttpServletRequest request) {
        SourceRequestPolicy.requireQueryParameters(request);
        String ownerId = owner(identity);
        SourceQueryService.DownloadPlan plan = queries.prepareOriginal(ownerId,
                sourceId.toString(), versionId.toString());
        MediaType mediaType;
        try {
            mediaType = MediaType.parseMediaType(plan.mediaType());
        } catch (IllegalArgumentException invalidStoredType) {
            mediaType = MediaType.APPLICATION_OCTET_STREAM;
        }
        StreamingResponseBody body = output -> queries.writeOriginal(plan, ownerId, output);
        return ResponseEntity.ok().contentType(mediaType).contentLength(plan.byteSize())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(plan.fileName(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CACHE_CONTROL, "no-store").body(body);
    }

    @GetMapping("/versions/{versionId}/processing-jobs/{jobId}")
    public ResponseEntity<ApiResponse<SourceImportService.JobStatus>> job(
            @AuthenticationPrincipal IdentityResponse identity, @PathVariable UUID sourceId,
            @PathVariable UUID versionId, @PathVariable UUID jobId, HttpServletRequest request) {
        SourceRequestPolicy.requireQueryParameters(request);
        return respond(request, 200, service.jobStatus(owner(identity), sourceId.toString(),
                versionId.toString(), jobId.toString()));
    }

    @GetMapping("/versions/{versionId}/text")
    public ResponseEntity<ApiResponse<SourceImportService.Text>> text(
            @AuthenticationPrincipal IdentityResponse identity, @PathVariable UUID sourceId,
            @PathVariable UUID versionId, HttpServletRequest request) {
        SourceRequestPolicy.requireQueryParameters(request);
        return respond(request, 200, service.text(owner(identity), sourceId.toString(), versionId.toString()));
    }

    @PostMapping(value = "/versions/{versionId}/processing-jobs/{jobId}/retry", consumes = "application/json")
    public ResponseEntity<ApiResponse<SourceImportService.Retry>> retry(
            @AuthenticationPrincipal IdentityResponse identity, @PathVariable UUID sourceId,
            @PathVariable UUID versionId, @PathVariable UUID jobId, @RequestBody JsonNode body,
            HttpServletRequest request) {
        SourceRequestPolicy.requireQueryParameters(request);
        SourceRequestPolicy.requireEmptyObject(body);
        return respond(request, 202, service.retry(owner(identity), sourceId.toString(),
                versionId.toString(), jobId.toString()));
    }

    @GetMapping("/deletion-preview")
    public ResponseEntity<ApiResponse<SourceDeletionService.Impact>> preview(
            @AuthenticationPrincipal IdentityResponse identity, @PathVariable UUID sourceId,
            HttpServletRequest request) {
        SourceRequestPolicy.requireQueryParameters(request);
        return respond(request, 200, deletions.preview(owner(identity), sourceId.toString()));
    }

    @PostMapping(value = "/deletions", consumes = "application/json")
    public ResponseEntity<ApiResponse<SourceDeletionService.Status>> confirm(
            @AuthenticationPrincipal IdentityResponse identity, @PathVariable UUID sourceId,
            @RequestBody JsonNode body, HttpServletRequest request) {
        SourceRequestPolicy.requireQueryParameters(request);
        if (body == null || !body.isObject() || body.size() != 1 || !body.has("impactVersion")
                || !body.get("impactVersion").isString()) throw SourceRequestPolicy.invalidRequest();
        return respond(request, 202, deletions.confirm(owner(identity), sourceId.toString(),
                body.get("impactVersion").asString()));
    }

    @GetMapping("/deletions/{deletionId}")
    public ResponseEntity<ApiResponse<SourceDeletionService.Status>> deletionStatus(
            @AuthenticationPrincipal IdentityResponse identity, @PathVariable UUID sourceId,
            @PathVariable UUID deletionId, HttpServletRequest request) {
        SourceRequestPolicy.requireQueryParameters(request);
        return respond(request, 200, deletions.status(owner(identity), sourceId.toString(), deletionId.toString()));
    }

    @PostMapping(value = "/deletions/{deletionId}/retry", consumes = "application/json")
    public ResponseEntity<ApiResponse<SourceDeletionService.Status>> retryDeletion(
            @AuthenticationPrincipal IdentityResponse identity, @PathVariable UUID sourceId,
            @PathVariable UUID deletionId, @RequestBody JsonNode body, HttpServletRequest request) {
        SourceRequestPolicy.requireQueryParameters(request);
        SourceRequestPolicy.requireEmptyObject(body);
        return respond(request, 202, deletions.retry(owner(identity), sourceId.toString(), deletionId.toString()));
    }

    private String owner(IdentityResponse identity) {
        if (identity == null) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请重新登录");
        }
        return identity.userId();
    }

    // 正文、处理与清理状态均属于私有响应。
    private <T> ResponseEntity<ApiResponse<T>> respond(HttpServletRequest request, int status, T data) {
        Object id = request.getAttribute(RequestIdFilter.ATTRIBUTE_NAME);
        return ResponseEntity.status(status).header("Cache-Control", "no-store")
                .body(ApiResponse.success(id instanceof String value ? value : "unknown", data));
    }
}
