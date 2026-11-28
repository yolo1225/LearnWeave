package com.example.learnweave.content.controller;

import com.example.learnweave.common.ApiResponse;
import com.example.learnweave.common.RequestIdFilter;
import com.example.learnweave.content.dto.CollectionDetailResponse;
import com.example.learnweave.content.dto.CollectionResponse;
import com.example.learnweave.content.dto.CreateCollectionRequest;
import com.example.learnweave.content.dto.RenameCollectionRequest;
import com.example.learnweave.content.service.CollectionService;
import com.example.learnweave.identity.dto.IdentityResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.Data;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@Data
@RestController
@RequestMapping("/api/v1/collections")
public class CollectionController {
    private final CollectionService collectionService;
    @PostMapping
    public ResponseEntity<ApiResponse<CollectionResponse>> create(
            @Valid @RequestBody CreateCollectionRequest body,
            Authentication authentication,
            HttpServletRequest request) {
        String owner = currentUserId(authentication);
        CollectionResponse data = collectionService.create(owner, body);
        return ResponseEntity.status(HttpStatus.CREATED)
                // 私人集合元数据不应被浏览器或代理缓存。
                .header("Cache-Control", "no-store")
                .body(ApiResponse.success(requestId(request), data));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<CollectionResponse>>> list(
            Authentication authentication,
            HttpServletRequest request) {
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .body(ApiResponse.success(requestId(request),
                        collectionService.listMine(currentUserId(authentication))));
    }

    private String currentUserId(Authentication authentication) {
        // CookieAuthenticationFilter 将 IdentityResponse 放入 Authentication principal。
        if (authentication == null || !(authentication.getPrincipal() instanceof IdentityResponse identity)) {
            throw new IllegalStateException("安全上下文中缺少有效用户身份");
        }
        return identity.userId();
    }

    private String requestId(HttpServletRequest request) {
        Object value = request.getAttribute(RequestIdFilter.ATTRIBUTE_NAME);
        return value instanceof String id ? id : "unknown";}

    // 将以下方法追加到 CollectionController 类体内。
    @GetMapping("/{collectionId}")
    public ResponseEntity<ApiResponse<CollectionDetailResponse>> get(
            @PathVariable UUID collectionId, Authentication authentication, HttpServletRequest request) {
        SourceRequestPolicy.requireQueryParameters(request);
        var data = collectionService.get(currentUserId(authentication), collectionId.toString());
        return ResponseEntity.ok().header("Cache-Control", "no-store")
                .body(ApiResponse.success(requestId(request), data));
    }

    @PatchMapping(value = "/{collectionId}", consumes = "application/json")
    public ResponseEntity<ApiResponse<CollectionDetailResponse>> rename(
            @PathVariable UUID collectionId, @Valid @RequestBody RenameCollectionRequest body,
            Authentication authentication, HttpServletRequest request) {
        SourceRequestPolicy.requireQueryParameters(request);
        var data = collectionService.rename(currentUserId(authentication), collectionId.toString(), body);
        return ResponseEntity.ok().header("Cache-Control", "no-store")
                .body(ApiResponse.success(requestId(request), data));
    }

    @DeleteMapping("/{collectionId}")
    public ResponseEntity<Void> delete(
            @PathVariable UUID collectionId, @RequestParam(required = false) Long expectedVersion,
            Authentication authentication, HttpServletRequest request) {
        SourceRequestPolicy.requireQueryParameters(request, "expectedVersion");
        if (expectedVersion == null || expectedVersion < 1) {
            throw SourceRequestPolicy.invalidRequest();
        }
        collectionService.delete(currentUserId(authentication), collectionId.toString(), expectedVersion);
        return ResponseEntity.noContent().header("Cache-Control", "no-store").build();
    }
}
