package com.example.learnweave.content.controller;

import com.example.learnweave.common.ApiResponse;
import com.example.learnweave.common.BusinessException;
import com.example.learnweave.common.RequestIdFilter;
import com.example.learnweave.content.service.SourceImportService;
import com.example.learnweave.content.service.SourceDeletionService;
import com.example.learnweave.identity.dto.IdentityResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/collections/{collectionId}")
public class CollectionSourceController {
    private final SourceImportService service;
    private final SourceDeletionService deletions;

    public CollectionSourceController(SourceImportService service, SourceDeletionService deletions) {
        this.service = service;
        this.deletions = deletions;
    }

    @GetMapping("/sources")
    public ResponseEntity<ApiResponse<SourceImportService.SourcePage>> list(
            @AuthenticationPrincipal IdentityResponse identity, @PathVariable UUID collectionId,
            HttpServletRequest request) {
        String owner = owner(identity);
        SourceRequestPolicy.requireQueryParameters(request, "limit", "cursor");
        int limit = 20;
        try {
            String value = request.getParameter("limit");
            if (value != null) limit = Integer.parseInt(value);
        } catch (NumberFormatException error) {
            throw SourceRequestPolicy.invalidRequest();
        }
        var page = service.listSources(owner, collectionId.toString(), limit,
                request.getParameter("cursor"));
        Object id = request.getAttribute(RequestIdFilter.ATTRIBUTE_NAME);
        return ResponseEntity.ok().header("Cache-Control", "no-store")
                .body(ApiResponse.success(id instanceof String value ? value : "unknown", page));
    }

    @DeleteMapping("/source-links/{linkId}")
    public ResponseEntity<Void> remove(@AuthenticationPrincipal IdentityResponse identity,
            @PathVariable UUID collectionId, @PathVariable UUID linkId, HttpServletRequest request) {
        SourceRequestPolicy.requireQueryParameters(request);
        deletions.remove(owner(identity), collectionId.toString(), linkId.toString());
        return ResponseEntity.noContent().header("Cache-Control", "no-store").build();
    }

    private String owner(IdentityResponse identity) {
        if (identity == null) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请重新登录");
        }
        return identity.userId();
    }
}
