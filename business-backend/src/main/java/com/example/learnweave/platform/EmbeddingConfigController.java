package com.example.learnweave.platform;

import com.example.learnweave.common.ApiResponse;
import com.example.learnweave.common.BusinessException;
import com.example.learnweave.common.RequestIdFilter;
import com.example.learnweave.content.controller.SourceRequestPolicy;
import com.example.learnweave.content.storage.IndexExecutorClient;
import com.example.learnweave.identity.dto.IdentityResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

/** 浏览器只访问管理员接口，内部服务凭据不交给浏览器。 */
@RestController
@RequestMapping("/api/v1/admin/embedding-config")
public class EmbeddingConfigController {
    private final IndexExecutorClient client;
    public EmbeddingConfigController(IndexExecutorClient client) { this.client = client; }

    @GetMapping
    public ResponseEntity<ApiResponse<JsonNode>> get(
            @AuthenticationPrincipal IdentityResponse identity, HttpServletRequest request) {
        requireAdmin(identity, request);
        return ok(request, client.call("GET", "/internal/v1/runtime/embedding", null));
    }

    @PutMapping(consumes = "application/json")
    public ResponseEntity<ApiResponse<JsonNode>> save(
            @AuthenticationPrincipal IdentityResponse identity, @RequestBody JsonNode body,
            HttpServletRequest request) {
        requireAdmin(identity, request);
        if (body == null || !body.isObject()) throw new BusinessException(
                HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "配置请求格式无效");
        return ok(request, client.call("PUT", "/internal/v1/runtime/embedding", body));
    }

    private void requireAdmin(IdentityResponse identity, HttpServletRequest request) {
        if (identity == null) throw new BusinessException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请重新登录");
        if (!"admin".equals(identity.role())) throw new BusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN", "此页面仅管理员可访问");
        SourceRequestPolicy.requireQueryParameters(request);
    }

    private ResponseEntity<ApiResponse<JsonNode>> ok(HttpServletRequest request, JsonNode data) {
        Object id = request.getAttribute(RequestIdFilter.ATTRIBUTE_NAME);
        return ResponseEntity.ok().header("Cache-Control", "no-store")
                .body(ApiResponse.success(id instanceof String value ? value : "unknown", data));
    }
}
