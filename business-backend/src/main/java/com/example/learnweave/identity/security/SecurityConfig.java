package com.example.learnweave.identity.security;

import com.example.learnweave.common.ApiError;
import com.example.learnweave.common.ApiResponse;
import com.example.learnweave.common.BusinessException;
import com.example.learnweave.common.RequestIdFilter;
import com.example.learnweave.identity.config.AuthProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.DefaultCsrfToken;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Spring Security 安全配置（框架标准 CSRF 版）。
 *
 * 设计思路：
 *  - 不再手写一整个 Guard 过滤器，而是把"CSRF token 比较"交还给框架的 CsrfFilter，
 *    项目只在前后各插一个轻量过滤器，分别负责【来源校验】和【在线会话认证】。
 *  - 整体链路顺序：OriginFilter（来源） -> CsrfFilter（框架比对 CSRF）
 *    -> CookieAuthenticationFilter（解析会话/设置认证） -> 业务 Controller。
 *
 * 声明框架安全策略，只对项目特有的来源与在线会话协议做适配。
 */
@Configuration
public class SecurityConfig {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(SecurityConfig.class);

    /**
     * 配置安全过滤器链。
     *
     * @param http           Spring Security 配置入口
     * @param sessionManager 项目自有的在线会话管理器（基于 Redis + JWT）
     * @param cookies        Cookie 读写工具，这里用于读取 access/refresh token 判定豁免
     * @param properties     鉴权相关配置（允许的来源、Cookie 是否 Secure 等）
     * @param objectMapper   统一 JSON 序列化，供错误响应使用
     * @return 构建好的 SecurityFilterChain
     */
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                            SessionManager sessionManager, CookieSessionWriter cookies,
                                            AuthProperties properties, ObjectMapper objectMapper) throws Exception {
        // 把统一的 JSON 错误写出逻辑封装成一个小工具，供各过滤器和异常处理器复用
        var errors = new SecurityErrors(objectMapper);

        // 仓库只读：CsrfFilter 校验 Header/Cookie；生成、写入、清除只由 SessionManager 管理。
        // 缺失 Cookie 时提供不可预测的比较值，使请求失败，但禁止框架写入未绑定会话的新 Cookie。
        var repository = new CsrfTokenRepository() {
            @Override
            public CsrfToken generateToken(HttpServletRequest request) {
                return new DefaultCsrfToken("X-CSRF-Token", "_csrf", cookies.randomToken());
            }
            @Override
            public void saveToken(CsrfToken token, HttpServletRequest request, HttpServletResponse response) {
                // 故意不写 Cookie，避免失败请求或框架认证策略覆盖业务会话的 CSRF。
            }
            @Override
            public CsrfToken loadToken(HttpServletRequest request) {
                String value = cookies.read(request, "csrf_token");
                return value == null || value.isBlank() ? null
                        : new DefaultCsrfToken("X-CSRF-Token", "_csrf", value);
            }
        };

        // 本 SPA 从 Cookie/JSON 读取原始 token，通过请求头提交；不使用模板的 XOR token。
        // 只接受请求头，避免 token 出现在 URL 查询参数中。
        // 覆盖默认的请求处理器：框架默认会兼容多种 token 编码，这里收紧为"只认请求头原值"。
        var handler = new CsrfTokenRequestAttributeHandler() {
            @Override
            public String resolveCsrfTokenValue(HttpServletRequest request,
                                                org.springframework.security.web.csrf.CsrfToken token) {
                // 只从配置指定的请求头（X-CSRF-Token）取 token，与 Cookie 中的值做比对
                return request.getHeader(token.getHeaderName());
            }
        };
        return http
                // 启用 CSRF 防护，使用上面的 Cookie 仓库与"只认请求头"的处理器
                .csrf(csrf -> csrf.csrfTokenRepository(repository)
                        .csrfTokenRequestHandler(handler)
                        // 仅无任何身份 Cookie 的重复退出豁免；有凭据时仍须通过 CSRF。
                        // 即：未登录状态调用 logout 不再强制要求 CSRF；一旦带着 access/refresh
                        // 凭据退出，就必须正常通过 CSRF 校验，避免被诱导跨站登出。
                        .ignoringRequestMatchers(request ->
                                "POST".equals(request.getMethod())
                                        && "/api/v1/auth/logout".equals(request.getServletPath())
                                        && cookies.read(request, "access_token") == null
                                        && cookies.read(request, "refresh_token") == null))
                // 关闭默认表单登录、HTTP Basic、请求缓存：认证完全走 Cookie + JWT 自有协议
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable())
                .requestCache(cache -> cache.disable())
                // 退出由现有 Controller 撤销 Redis 会话，不使用默认 /logout 页面。
                .logout(logout -> logout.disable())
                // 不创建 Servlet HttpSession；在线会话仍明确保存在 Redis。
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // 配置请求授权规则
                .authorizeHttpRequests(auth -> auth
                        // 仅允许容器错误分派；直接访问业务路径仍按原规则鉴权。
                        .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ERROR).permitAll()
                        // 注册/登录/取 CSRF/刷新/退出/健康检查：放行，无需登录态
                        .requestMatchers("/api/v1/auth/register", "/api/v1/auth/login",
                                "/api/v1/auth/csrf", "/api/v1/auth/refresh", "/api/v1/auth/logout",
                                "/actuator/health").permitAll()
                        // 管理端接口需要 ADMIN 角色
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        // 其余接口一律要求已认证
                        .anyRequest().authenticated())
                // 配置认证/授权失败的统一 JSON 响应
                .exceptionHandling(exceptions -> exceptions
                        // 未认证：返回 401，提示重新登录
                        .authenticationEntryPoint((req, res, ex) -> errors.fail(req, res,
                                HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请重新登录"))
                        // 无权限：返回 403
                        .accessDeniedHandler((req, res, ex) -> {
                            // CsrfFilter 也使用这个处理器，保留前端已有的错误码。
                            // CsrfException 说明是 CSRF 校验失败，与真正的"越权"区分开
                            boolean csrf = ex instanceof CsrfException;
                            errors.fail(req, res, HttpStatus.FORBIDDEN,
                                    csrf ? "CSRF_INVALID" : "FORBIDDEN",
                                    csrf ? "请求校验失败，请刷新页面" : "无权进行此操作");
                        }))
                // 来源检查先执行；CSRF 比较由框架执行；会话认证随后执行。
                // OriginFilter 排在 CsrfFilter 之前：先拦掉不可信来源，再由框架比对 CSRF token
                .addFilterBefore(new OriginFilter(properties, errors), CsrfFilter.class)
                // CookieAuthenticationFilter 排在 CsrfFilter 之后：CSRF 通过后才解析会话并设置认证
                .addFilterAfter(new CookieAuthenticationFilter(sessionManager, errors), CsrfFilter.class)
                .build();
    }

    /**
     * 额外的服务端来源限制。CORS 不能替代此规则或 CSRF token 校验。
     * 职责：对"非安全方法"（POST/PUT/DELETE 等）校验 Origin/Referer 是否属于可信来源，
     * 与框架的 CSRF token 比对形成两道独立防线。
     */
    private static final class OriginFilter extends OncePerRequestFilter {
        private final AuthProperties properties;
        private final SecurityErrors errors;

        OriginFilter(AuthProperties properties, SecurityErrors errors) {
            this.properties = properties;
            this.errors = errors;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                        FilterChain chain) throws ServletException, IOException {
            // 使用框架的安全方法定义，避免自己维护另一份 GET/HEAD/TRACE/OPTIONS 清单。
            // CsrfFilter.DEFAULT_CSRF_MATCHER 等价于"非安全方法才需要 CSRF 防护"。
            if (CsrfFilter.DEFAULT_CSRF_MATCHER.matches(request)) {
                String origin = request.getHeader("Origin");
                // 只有 Origin 缺失时才回退；Origin: null 或不可信来源不能靠 Referer 放行。
                if (origin == null) origin = refererOrigin(request.getHeader("Referer"));
                // Origin 仍为空、或不在白名单内，直接判 CSRF 校验失败（403）
                if (origin == null || !properties.allowedOrigins().contains(origin)) {
                    errors.fail(request, response, HttpStatus.FORBIDDEN,
                            "CSRF_INVALID", "请求校验失败，请刷新页面");
                    return; // 已写响应，终止过滤器链
                }
            }
            // 来源可信（或本为安全方法），放行到下一个过滤器
            chain.doFilter(request, response);
        }

        /**
         * 从 Referer 头中提取"协议://主机[:端口]"形式的 Origin。
         * 任何畸形/缺主机的 Referer 都按"不可信"返回 null。
         */
        private String refererOrigin(String referer) {
            if (referer == null) return null;
            try {
                URI uri = URI.create(referer);
                if (uri.getHost() == null || uri.getScheme() == null) return null;
                // 拼接 scheme://host，端口存在才追加 :port
                return uri.getScheme() + "://" + uri.getHost()
                        + (uri.getPort() < 0 ? "" : ":" + uri.getPort());
            } catch (IllegalArgumentException exception) {
                return null; // 畸形来源按不可信处理。
            }
        }
    }

    /**
     * 把项目在线身份转换为 Spring Authentication，不重复实现 JWT 签名或接口授权。
     * 职责：在非公开接口上，用 SessionManager 解析出当前用户身份，转换成 Spring Security 的
     * 认证对象放入上下文，从而让后续的 hasRole("ADMIN")、authenticated() 等规则生效。
     */
    private static final class CookieAuthenticationFilter extends OncePerRequestFilter {
        // 公开接口白名单：这些路径不在此过滤器解析会话（认证由各自的登录/刷新逻辑负责）
        private static final Set<String> PUBLIC = Set.of(
                "/api/v1/auth/register", "/api/v1/auth/login", "/api/v1/auth/csrf",
                "/api/v1/auth/refresh", "/api/v1/auth/logout", "/actuator/health");
        private final SessionManager sessions;
        private final SecurityErrors errors;

        CookieAuthenticationFilter(SessionManager sessions, SecurityErrors errors) {
            this.sessions = sessions;
            this.errors = errors;
        }

        @Override
        protected boolean shouldNotFilter(HttpServletRequest request) {
            // refresh/logout 必须允许 access 已过期，由各自服务检查 refresh/session。
            // 命中白名单的接口整个跳过本过滤器（返回 true = 不执行本过滤器）。
            return request.getDispatcherType() == jakarta.servlet.DispatcherType.ERROR
                    || PUBLIC.contains(request.getServletPath());
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                        FilterChain chain) throws ServletException, IOException {
            try {
                // current 内部复用 JwtDecoder，并核对 Redis 会话和数据库当前状态/版本。
                var identity = sessions.current(request);
                if (CsrfFilter.DEFAULT_CSRF_MATCHER.matches(request)) {
                    // 框架已比较头与 Cookie；这里仅补充项目要求的会话摘要绑定。
                    // 即校验"Access Token 与发起请求的会话/CSRF 绑定"，防 Token 被盗后跨会话滥用。
                    sessions.requireAccessCsrf(request);
                }
                // 把业务身份对象包装成 Spring Security 的认证令牌，并赋予对应角色
                var authentication = new UsernamePasswordAuthenticationToken(identity, null,
                        List.of(new SimpleGrantedAuthority(identity.role().equals("admin")
                                ? "ROLE_ADMIN" : "ROLE_USER")));
                // 使用 createEmptyContext 新建上下文再写入，避免线程复用时残留旧认证
                var context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(authentication);
                SecurityContextHolder.setContext(context);
            } catch (BusinessException exception) {
                // 业务异常（如会话失效、CSRF 绑定失败）：按其自带的状态码/错误码直接返回
                errors.fail(request, response, exception.getStatus(), exception.getCode(), exception.getMessage());
                return;
            } catch (JwtException exception) {
                // JWT 解析/验签失败：401 要求重新登录
                errors.fail(request, response, HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请重新登录");
                return;
            } catch (DataAccessException exception) {
                // Redis 访问异常：503 服务暂时不可用
                log.error("authentication_dependency_failed requestId={}",
                        request.getAttribute(RequestIdFilter.ATTRIBUTE_NAME), exception);
                errors.fail(request, response, HttpStatus.SERVICE_UNAVAILABLE,
                        "IDENTITY_UNAVAILABLE", "身份服务暂时不可用");
                return;
            }
            // 不捕获下游 MVC 异常，避免重复写响应；上下文生命周期由安全链管理。
            chain.doFilter(request, response);
        }
    }

    /**
     * 安全链发生在 Controller 之前，需要单独适配项目统一 JSON 错误格式。
     * 职责：过滤器/异常处理器无法走全局异常处理（ControllerAdvice），
     * 因此在此手动把错误写成形如 ApiResponse.failure(...) 的 JSON 响应。
     */
    private static final class SecurityErrors {
        private final ObjectMapper objectMapper;

        SecurityErrors(ObjectMapper objectMapper) {
            this.objectMapper = objectMapper;
        }

        /**
         * 写出统一 JSON 错误响应。
         *
         * @param status  HTTP 状态码
         * @param code    业务错误码（如 AUTH_REQUIRED / CSRF_INVALID）
         * @param message 给前端的提示信息
         */
        void fail(HttpServletRequest request, HttpServletResponse response,
                  HttpStatus status, String code, String message) throws IOException {
            // 正常由 RequestIdFilter 初始化；过滤器独立测试或异常分派时提供兜底。
            // 保证错误响应里始终带有可追踪的 RequestId。
            if (!(request.getAttribute(RequestIdFilter.ATTRIBUTE_NAME) instanceof String)) {
                String id = UUID.randomUUID().toString();
                request.setAttribute(RequestIdFilter.ATTRIBUTE_NAME, id);
                response.setHeader(RequestIdFilter.HEADER_NAME, id);
            }
            response.setStatus(status.value());
            response.setContentType("application/json;charset=UTF-8");
            response.setHeader("Cache-Control", "no-store"); // 含身份语义的错误响应禁止缓存
            String id = (String) request.getAttribute(RequestIdFilter.ATTRIBUTE_NAME);
            // 统一封装成 ApiResponse.failure(requestId, ApiError(code, message, null))
            objectMapper.writeValue(response.getOutputStream(),
                    ApiResponse.failure(id, new ApiError(code, message, null)));
        }
    }
}
