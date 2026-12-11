package com.example.learnweave.content.controller;

import com.example.learnweave.common.ApiResponse;
import com.example.learnweave.common.BusinessException;
import com.example.learnweave.common.RequestIdFilter;
import com.example.learnweave.content.service.SourceImportService;
import com.example.learnweave.identity.dto.IdentityResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;
import java.util.UUID;

/** Collection-scoped upload registrations, before a source identity exists. */
@RestController
@RequestMapping("/api/v1/collections/{collectionId}/source-uploads")
public class SourceUploadController {
    private final SourceImportService service;

    public SourceUploadController(SourceImportService service) {
        this.service = service;
    }

    public record Request(@NotNull String fileName, @NotNull Long byteSize,
                          boolean externalProcessingConsent) {}

    @PostMapping
    public ResponseEntity<ApiResponse<SourceImportService.Prepared>> prepare(
            @AuthenticationPrincipal IdentityResponse identity, @PathVariable UUID collectionId,
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody Request body,
            HttpServletRequest request) {
        if (identity == null) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请重新登录");
        }
        SourceRequestPolicy.requireQueryParameters(request);
        var result = body.externalProcessingConsent()
                ? service.prepare(identity.userId(), collectionId.toString(), key, body.fileName(), body.byteSize(), true)
                : service.prepare(identity.userId(), collectionId.toString(), key, body.fileName(), body.byteSize());
        Object requestId = request.getAttribute(RequestIdFilter.ATTRIBUTE_NAME);
        // 签名 URL 提供临时写入权限，不进入客户端缓存。
        return ResponseEntity.status(result.replayed() ? 200 : 201)
                .header("Cache-Control", "no-store")
                .body(ApiResponse.success(requestId instanceof String id ? id : "unknown", result.data()));
    }
    @PostMapping(value = "/{uploadId}/complete", consumes = "application/json")
    public ResponseEntity<ApiResponse<SourceImportService.Published>> complete(
            @AuthenticationPrincipal IdentityResponse identity, @PathVariable UUID collectionId,
            @PathVariable UUID uploadId, @RequestBody JsonNode body, HttpServletRequest request) {
        if (identity == null) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请重新登录");
        }
        SourceRequestPolicy.requireQueryParameters(request);
        SourceRequestPolicy.requireEmptyObject(body);
        var result = service.complete(identity.userId(), collectionId.toString(), uploadId.toString());
        Object id = request.getAttribute(RequestIdFilter.ATTRIBUTE_NAME);
        return ResponseEntity.status(result.status()).header("Cache-Control", "no-store")
                .body(ApiResponse.success(id instanceof String value ? value : "unknown", result.data()));
    }

    // 仅按当前登录账号和所属集合查询该登记。
    @GetMapping("/{uploadId}")
    public ResponseEntity<ApiResponse<SourceImportService.UploadStatus>> status(
            @AuthenticationPrincipal IdentityResponse identity, @PathVariable UUID collectionId,
            @PathVariable UUID uploadId, HttpServletRequest request) {
        if (identity == null) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请重新登录");
        }
        SourceRequestPolicy.requireQueryParameters(request);
        var data = service.uploadStatus(identity.userId(), collectionId.toString(), uploadId.toString());
        Object id = request.getAttribute(RequestIdFilter.ATTRIBUTE_NAME);
        return ResponseEntity.ok().header("Cache-Control", "no-store")
                .body(ApiResponse.success(id instanceof String value ? value : "unknown", data));
    }

    @PostMapping(value = "/{uploadId}/cancel", consumes = "application/json")
    public ResponseEntity<ApiResponse<SourceImportService.UploadStatus>> cancel(
            @AuthenticationPrincipal IdentityResponse identity, @PathVariable UUID collectionId,
            @PathVariable UUID uploadId, @RequestBody JsonNode body, HttpServletRequest request) {
        if (identity == null) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请重新登录");
        }
        SourceRequestPolicy.requireQueryParameters(request);
        SourceRequestPolicy.requireEmptyObject(body);
        var data = service.cancelUpload(identity.userId(), collectionId.toString(), uploadId.toString());
        Object id = request.getAttribute(RequestIdFilter.ATTRIBUTE_NAME);
        return ResponseEntity.ok().header("Cache-Control", "no-store")
                .body(ApiResponse.success(id instanceof String value ? value : "unknown", data));
    }
}
