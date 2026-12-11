package com.example.learnweave.content.controller;

import com.example.learnweave.common.ApiResponse;
import com.example.learnweave.common.BusinessException;
import com.example.learnweave.common.RequestIdFilter;
import com.example.learnweave.identity.dto.IdentityResponse;
import com.example.learnweave.platform.PlatformConfigService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/source-capabilities")
public class SourceCapabilitiesController {
    private final PlatformConfigService config;
    public SourceCapabilitiesController(PlatformConfigService config) { this.config = config; }

    public record Capabilities(long configVersion, List<String> formats,
                               long pdfMaxFileBytes, long textMaxFileBytes) {}

    @GetMapping
    public ResponseEntity<ApiResponse<Capabilities>> get(
            @AuthenticationPrincipal IdentityResponse identity, HttpServletRequest request) {
        SourceRequestPolicy.requireQueryParameters(request);
        if (identity == null) throw new BusinessException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请重新登录");
        var value = config.effective();
        List<String> formats = value.pdfEnabled()&&value.mineruKeyConfigured()
                ? List.of("txt", "md", "markdown", "pdf") : List.of("txt", "md", "markdown");
        Object requestId = request.getAttribute(RequestIdFilter.ATTRIBUTE_NAME);
        return ResponseEntity.ok().header("Cache-Control", "no-store")
                .body(ApiResponse.success(requestId instanceof String id ? id : "unknown",
                        new Capabilities(value.version(), formats, value.pdfMaxFileBytes(), value.textMaxFileBytes())));
    }
}
