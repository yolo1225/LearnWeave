package com.example.learnweave.platform;

import com.example.learnweave.common.ApiResponse;
import com.example.learnweave.common.BusinessException;
import com.example.learnweave.common.RequestIdFilter;
import com.example.learnweave.identity.dto.IdentityResponse;
import com.example.learnweave.content.controller.SourceRequestPolicy;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/platform-config")
public class PlatformConfigController {
    private final PlatformConfigService configs;
    private final ObjectMapper json;

    public PlatformConfigController(PlatformConfigService configs, ObjectMapper json) {
        this.configs = configs;
        this.json = json;
    }

    public record UpdateRequest(long expectedVersion, boolean pdfEnabled, long pdfMaxFileBytes,
                                long textMaxFileBytes, String mineruModelVersion, int topK,
                                String mineruApiKey, String reason, PdfProcessingLimits pdfLimits) {}

    @GetMapping
    public ResponseEntity<ApiResponse<PlatformConfigService.Snapshot>> get(
            @AuthenticationPrincipal IdentityResponse identity, HttpServletRequest request) {
        SourceRequestPolicy.requireQueryParameters(request);
        return ok(request, configs.current(actor(identity)));
    }

    @GetMapping("/revisions")
    public ResponseEntity<ApiResponse<List<PlatformConfigService.Snapshot>>> history(
            @AuthenticationPrincipal IdentityResponse identity, HttpServletRequest request) {
        actor(identity);
        SourceRequestPolicy.requireQueryParameters(request);
        return ok(request, configs.history());
    }

    @PutMapping(consumes = "application/json")
    public ResponseEntity<ApiResponse<PlatformConfigService.Snapshot>> update(
            @AuthenticationPrincipal IdentityResponse identity, @RequestBody JsonNode body,
            HttpServletRequest request) {
        String actor = actor(identity);
        SourceRequestPolicy.requireQueryParameters(request);
        if (body == null || !body.isObject()) throw invalid();
        try {
            UpdateRequest value = json.treeToValue(body, UpdateRequest.class);
            return updateValue(actor, value, request);
        } catch (Exception error) {
            if (error instanceof BusinessException business) throw business;
            throw invalid();
        }
    }

    private ResponseEntity<ApiResponse<PlatformConfigService.Snapshot>> updateValue(
            String actor, UpdateRequest value, HttpServletRequest request) {
        return ok(request, configs.update(actor, new PlatformConfigService.Change(value.expectedVersion(),
                value.pdfEnabled(), value.pdfMaxFileBytes(), value.textMaxFileBytes(),
                value.mineruModelVersion(), value.topK(), value.mineruApiKey(), value.reason(),
                value.pdfLimits() == null ? PdfProcessingLimits.defaults(value.pdfMaxFileBytes()) : value.pdfLimits())));
    }

    private String actor(IdentityResponse identity) {
        if (identity == null) throw new BusinessException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请重新登录");
        return identity.userId();
    }

    private BusinessException invalid() {
        return new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "配置请求格式无效");
    }

    private <T> ResponseEntity<ApiResponse<T>> ok(HttpServletRequest request, T data) {
        Object value = request.getAttribute(RequestIdFilter.ATTRIBUTE_NAME);
        return ResponseEntity.ok().header("Cache-Control", "no-store")
                .body(ApiResponse.success(value instanceof String id ? id : "unknown", data));
    }
}
