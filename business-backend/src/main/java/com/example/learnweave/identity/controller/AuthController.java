package com.example.learnweave.identity.controller;

import com.example.learnweave.common.ApiResponse;
import com.example.learnweave.common.BusinessException;
import com.example.learnweave.common.RequestIdFilter;
import com.example.learnweave.identity.dto.IdentityResponse;
import com.example.learnweave.identity.dto.ChangePasswordRequest;
import com.example.learnweave.identity.dto.PasswordChangeResponse;
import com.example.learnweave.identity.dto.LoginRequest;
import com.example.learnweave.identity.dto.RegisterRequest;
import com.example.learnweave.identity.service.AccountService;
import com.example.learnweave.identity.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AccountService accountService;
    private final AuthService authService;

    public AuthController(AccountService accountService, AuthService authService) {
        this.accountService = accountService;
        this.authService = authService;
    }

    @PostMapping("/register")
    public ResponseEntity<ApiResponse<IdentityResponse>> register(@Valid @RequestBody RegisterRequest body, HttpServletRequest request){
        IdentityResponse identityResponse = accountService.register(body);
        Object value = request.getAttribute(RequestIdFilter.ATTRIBUTE_NAME);
        String requestId = value instanceof  String id ? id : "unknown";
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(requestId,identityResponse));
    }

    @PostMapping(value = "/login",consumes = "application/json")
    public ResponseEntity<ApiResponse<IdentityResponse>> login(
            @Valid @RequestBody LoginRequest body,
            HttpServletRequest request,
            HttpServletResponse response){
        return ok(request,authService.login(body,request,response));

    }

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<IdentityResponse>> me(HttpServletRequest request){
        return ok(request,authService.me(request));
    }

    // CSRF 引导接口：给"尚未登录"的前端发放第一枚 csrf_token 种子。
    // 只返回 csrfToken，不返回任何身份凭证（此时用户没有身份，也不能有）。
    // 需要 response：因为 csrf_token 要通过 Set-Cookie 写给浏览器。
    @GetMapping("/csrf")
    public ResponseEntity<ApiResponse<Map<String,String>>> csrf(HttpServletRequest request,HttpServletResponse response){
        return ok(request,Map.of("csrfToken", authService.csrf(request,response)));
    }

    // 无感刷新：用 refresh_token 换新的 access_token（及轮换后的新 refresh_token）。
    // 请求体为空，所有信息都从 Cookie 里读；新 Token 也直接写回 Cookie，
    // 所以响应体只返回一个 refreshed=true 的标记，不暴露任何 Token 明文。
    @PostMapping("/refresh")
    public ResponseEntity<ApiResponse<Map<String,Boolean>>> refresh(HttpServletRequest request,HttpServletResponse response){
        authService.refresh(request,response);
        return ok(request,Map.of("refreshed",true));
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Map<String,Boolean>>> logout(HttpServletRequest request,HttpServletResponse response){
        authService.logout(request,response);
        return ok(request,Map.of("loggedOut",true));
    }

    @PutMapping(value = "/password", consumes = "application/json")
    public ResponseEntity<ApiResponse<PasswordChangeResponse>> changePassword(
            @AuthenticationPrincipal IdentityResponse identity,
            @Valid @RequestBody ChangePasswordRequest body,
            HttpServletRequest request,
            HttpServletResponse response) {
        if (identity == null) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请重新登录");
        }
        accountService.changePassword(identity.userId(), body.currentPassword(), body.newPassword(), requestId(request));
        authService.clearCookies(response);
        return ResponseEntity.ok().header("Cache-Control", "no-store")
                .body(ApiResponse.success(requestId(request), new PasswordChangeResponse(true, true)));
    }

    /**
     * 统一成功响应构造器：200 + no-store + ApiResponse 包装。
     * 抽成泛型私有方法，避免每个接口重复写一遍 header 和包装逻辑。
     */
    private <T> ResponseEntity<ApiResponse<T>> ok(HttpServletRequest request,T data){
        return ResponseEntity.ok().header("Cache-Control","no-store").body(ApiResponse.success(requestId(request),data));
    }

    /**
     * 从请求属性中取出 RequestIdFilter 在最前面生成的追踪 ID。
     * 用 instanceof 做防御性类型检查，属性缺失时降级为 "unknown"，避免 NPE。
     */
    private String requestId(HttpServletRequest request){
        Object value = request.getAttribute(RequestIdFilter.ATTRIBUTE_NAME);
        return value instanceof String id ? id : "unknown";
    }
}
