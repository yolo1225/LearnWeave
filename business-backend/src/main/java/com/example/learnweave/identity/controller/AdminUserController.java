package com.example.learnweave.identity.controller;

import com.example.learnweave.common.ApiResponse;
import com.example.learnweave.common.BusinessException;
import com.example.learnweave.common.RequestIdFilter;
import com.example.learnweave.identity.dto.AdminPasswordResetRequest;
import com.example.learnweave.identity.dto.AdminPasswordResetResponse;
import com.example.learnweave.identity.dto.AdminSessionsRevokeRequest;
import com.example.learnweave.identity.dto.AdminSessionsRevokeResponse;
import com.example.learnweave.identity.dto.AdminUserPage;
import com.example.learnweave.identity.dto.AdminUserRoleRequest;
import com.example.learnweave.identity.dto.AdminUserStatusRequest;
import com.example.learnweave.identity.dto.AdminUserSummary;
import com.example.learnweave.identity.dto.IdentityResponse;
import com.example.learnweave.identity.service.AccountService;
import com.example.learnweave.identity.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/users")
public class AdminUserController {
    private final AccountService accountService;
    private final AuthService authService;

    public AdminUserController(AccountService accountService, AuthService authService) {
        this.accountService = accountService;
        this.authService = authService;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<AdminUserPage>> list(
            @AuthenticationPrincipal IdentityResponse identity,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String after,
            @RequestParam(defaultValue = "20") int limit,
            HttpServletRequest request) {
        requireIdentity(identity);
        requireOnlyQueryParameters(request, "status", "after", "limit");
        AdminUserPage data = accountService.listUsers(identity.userId(), status, after, limit);
        return ok(request, data);
    }

    @PatchMapping(value = "/{userId}/status", consumes = "application/json")
    public ResponseEntity<ApiResponse<AdminUserSummary>> changeStatus(
            @AuthenticationPrincipal IdentityResponse identity,
            @PathVariable String userId,
            @Valid @RequestBody AdminUserStatusRequest body,
            HttpServletRequest request) {
        requireIdentity(identity);
        return ok(request, accountService.changeStatus(identity.userId(), userId, body.status(),
                body.expectedVersion(), body.adminPassword(), requestId(request)));
    }

    @PutMapping(value = "/{userId}/role", consumes = "application/json")
    public ResponseEntity<ApiResponse<AdminUserSummary>> changeRole(
            @AuthenticationPrincipal IdentityResponse identity,
            @PathVariable String userId,
            @Valid @RequestBody AdminUserRoleRequest body,
            HttpServletRequest request) {
        requireIdentity(identity);
        return ok(request, accountService.changeRole(identity.userId(), userId, body.role(),
                body.expectedVersion(), body.adminPassword(), requestId(request)));
    }

    @PostMapping(value = "/{userId}/reset-password", consumes = "application/json")
    public ResponseEntity<ApiResponse<AdminPasswordResetResponse>> resetPassword(
            @AuthenticationPrincipal IdentityResponse identity,
            @PathVariable String userId,
            @Valid @RequestBody AdminPasswordResetRequest body,
            HttpServletRequest request) {
        requireIdentity(identity);
        accountService.resetPassword(identity.userId(), userId, body.password(),
                body.adminPassword(), requestId(request));
        return ok(request, new AdminPasswordResetResponse(true));
    }

    @PostMapping(value = "/{userId}/revoke-sessions", consumes = "application/json")
    public ResponseEntity<ApiResponse<AdminSessionsRevokeResponse>> revokeSessions(
            @AuthenticationPrincipal IdentityResponse identity,
            @PathVariable String userId,
            @Valid @RequestBody AdminSessionsRevokeRequest body,
            HttpServletRequest request,
            HttpServletResponse response) {
        requireIdentity(identity);
        accountService.revokeSessions(identity.userId(), userId, body.adminPassword(), requestId(request));
        if (identity.userId().equals(userId)) authService.clearCookies(response);
        return ok(request, new AdminSessionsRevokeResponse(true));
    }

    private <T> ResponseEntity<ApiResponse<T>> ok(HttpServletRequest request, T data) {
        return ResponseEntity.ok().header("Cache-Control", "no-store")
                .body(ApiResponse.success(requestId(request), data));
    }

    private String requestId(HttpServletRequest request) {
        Object value = request.getAttribute(RequestIdFilter.ATTRIBUTE_NAME);
        return value instanceof String id ? id : "unknown";
    }

    private void requireIdentity(IdentityResponse identity) {
        if (identity == null) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请重新登录");
        }
    }

    private void requireOnlyQueryParameters(HttpServletRequest request, String... accepted) {
        Map<String, String[]> query = request.getParameterMap();
        for (String key : query.keySet()) {
            boolean allowed = false;
            for (String name : accepted) if (name.equals(key)) allowed = true;
            if (!allowed) throw new BusinessException(HttpStatus.BAD_REQUEST,
                    "INVALID_REQUEST", "查询参数不符合接口约定");
        }
    }
}
