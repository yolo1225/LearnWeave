package com.example.learnweave.identity.security;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.example.learnweave.common.BusinessException;
import com.example.learnweave.identity.config.AuthProperties;
import com.example.learnweave.identity.dto.IdentityResponse;
import com.example.learnweave.identity.dto.LoginRequest;
import com.example.learnweave.identity.entity.IdentityUser;
import com.example.learnweave.identity.mapper.IdentityUserMapper;
import com.example.learnweave.identity.mapper.LearnerLinkMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.View;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Map;

/**
 * 会话管理器（身份认证的业务编排核心）。
 *
 * 它是登录/刷新/退出/取当前用户等流程的"总调度"，把下面这些组件串成完整链路：
 *  - IdentityUserMapper / LearnerLinkMapper：查用户与学习身份
 *  - PasswordEncoder：密码校验（BCrypt）
 *  - RedisSessionStore：在 Redis 中维护会话状态（refresh token 生命周期）
 *  - JwtTokenService：签发/校验 Access Token（JWT）
 *  - CookieSessionWriter：读写 HttpOnly Cookie、生成随机串与摘要
 *  - LoginRateLimiter：登录限流，防暴力破解
 *
 * 整体安全模型（双 Token）：
 *  - Access Token：短命 JWT，放 HttpOnly Cookie，浏览器自动携带，用于快速鉴权。
 *  - Refresh Token：长命随机串（sid.secret），放受限路径的 HttpOnly Cookie，用于续签。
 *  - 会话状态存 Redis：支持主动撤销（退出、改密码、封禁秒级生效）。
 *  - CSRF Token：普通 Cookie，前端读取后回传请求头，与会话摘要绑定做双重校验。
 */
@Component
public class SessionManager {
    private final IdentityUserMapper identityUserMapper;
    private final LearnerLinkMapper learnerLinkMapper;
    private final PasswordEncoder passwordEncoder;
    private final RedisSessionStore redisSessionStore;
    private final JwtTokenService jwtTokenService;
    private final CookieSessionWriter cookieSessionWriter;
    private final LoginRateLimiter loginRateLimiter;
    private final AuthProperties authProperties;
    private final String dummyPasswordHash;
    private final View error;

    public SessionManager(IdentityUserMapper identityUserMapper,
                          LearnerLinkMapper learnerLinkMapper, PasswordEncoder passwordEncoder,
                          RedisSessionStore redisSessionStore, JwtTokenService jwtTokenService,
                          CookieSessionWriter cookieSessionWriter, LoginRateLimiter loginRateLimiter,
                          AuthProperties authProperties, View error) {
        this.identityUserMapper = identityUserMapper;
        this.learnerLinkMapper = learnerLinkMapper;
        this.passwordEncoder = passwordEncoder;
        this.redisSessionStore = redisSessionStore;
        this.jwtTokenService = jwtTokenService;
        this.cookieSessionWriter = cookieSessionWriter;
        this.loginRateLimiter = loginRateLimiter;
        this.authProperties = authProperties;
        dummyPasswordHash = passwordEncoder.encode(cookieSessionWriter.randomToken());
        this.error = error;
    }

    /**
     * 登录：校验凭证 -> 创建 Redis 会话 -> 签发双 Token 并写入 Cookie。
     *
     * @param body     登录请求（用户名 + 密码）
     * @param request  HTTP 请求（取客户端 IP 做限流）
     * @param response HTTP 响应（写入 access/refresh/csrf 三个 Cookie）
     * @return 当前用户身份信息
     */
    public IdentityResponse login(LoginRequest body, HttpServletRequest request, HttpServletResponse response){
        String username = body.username().strip().toLowerCase(Locale.ROOT);
        //BCrypt 最多处理72字节，超出部分会静默截断造成安全隐患，这里直接拒绝
        if (body.password().getBytes(StandardCharsets.UTF_8).length > 72){
            throw error(HttpStatus.UNPROCESSABLE_ENTITY,"VALIDATION_ERROR","密码UTF-8编码不得超过72字节");
        }
        //先查限流
        long retry = loginRateLimiter.retryAfter(username,request.getRemoteAddr());
        if (retry> 0){
            response.setHeader("Retry-After",Long.toString(retry));
            throw error(HttpStatus.TOO_MANY_REQUESTS,"RATE_LIMITED","登录尝试过多，请稍后重试");

        }
        //按用户名查用户
        IdentityUser user = identityUserMapper.selectOne(Wrappers.<IdentityUser>lambdaQuery().eq(IdentityUser::getUsername,username));
        boolean matches = passwordEncoder.matches(body.password(), user == null ? dummyPasswordHash : user.getPasswordHash());
        //三种失败统一处理：用户不存在/ 密码不匹配 / 账号被禁用
        if (user == null || !matches || !"active".equals(user.getStatus())){
            loginRateLimiter.failure(username,request.getRemoteAddr());
            // 失败后在查一次限流，如果这次刚好达到阈值，返回429，而非401
            //让前端知道要等待而不是继续尝试
            retry = loginRateLimiter.retryAfter(username,request.getRemoteAddr());
            if (retry > 0){
                response.setHeader("Retry-After",Long.toString(retry));
                throw error(HttpStatus.TOO_MANY_REQUESTS,"RATE_LIMITED","登录尝试过多，请稍后重试");

            }
            //未触顶则给出统一的模糊提示，不暴露是账号问题还是密码问题
            throw  error(HttpStatus.UNAUTHORIZED,"INVALID_CREDENTIALS","用户名或密码错误");
        }
        //登录成功，组装返回给前端的身份信息
        IdentityResponse identityResponse = identity(user);
        String sid = cookieSessionWriter.randomToken();
        String secret = cookieSessionWriter.randomToken();
        String csrf = cookieSessionWriter.sessionCsrf(sid);

        Instant expires = Instant.now().plus(authProperties.sessionDays(), ChronoUnit.DAYS);
        // 在Redis建立会话：只存secret与csrf 的 SHA-256 摘要，不存明文
        redisSessionStore.create(sid,user.getPublicId(),user.getAuthVersion(),cookieSessionWriter.digest(secret),cookieSessionWriter.digest(csrf),expires);
        //二次核验，防止在登录过程中账号被禁用或者改密
        checkUser(user.getPublicId(),Long.toString(user.getAuthVersion()));

        loginRateLimiter.success(username);

        writeCookies(response,user,sid,secret,csrf,expires);
        return identityResponse;
    }

    /**
     * 获取当前登录用户：校验 Access Token(JWT) 并与 Redis 会话交叉核对。
     *
     * @param request HTTP 请求（从中读 access_token Cookie）
     * @return 当前用户身份信息
     */
     public IdentityResponse current(HttpServletRequest request){
         String token = cookieSessionWriter.read(request,"access_token");
         if (token == null) throw unauthorized();

         // 验签并解析JWT （签名错误/过期都会抛出JwtException，由上层过滤器转401
         Jwt jwt = jwtTokenService.verify(token);
         //从JWT中取出会话ID，再回到Redis取会话状态
         String sid = jwt.getClaimAsString("sid");
         Map<String,String> session = session(sid);
         //双重核对：JWT的userId，authVersion必须与Redis的会话一致
         if (!jwt.getSubject().equals(session.get("userId")) || !Long.toString(((Number)jwt.getClaims().get("ver")).longValue()).equals(session.get("authVersion")))
             throw unauthorized();
         return identity(checkUser(session.get("userId"),session.get("authVersion")));

     }

    /**
     * 刷新：用旧的 Refresh Token 换一套新令牌（令牌轮换，防重放）。
     *
     * @param request  HTTP 请求（读 refresh_token、csrf_token）
     * @param response HTTP 响应（写入轮换后的新 Cookie）
     */
    public void refresh(HttpServletRequest request, HttpServletResponse response) {
        // 解析 refresh_token Cookie，拆成 [sid, secret]，格式不符直接判失效
        String[] parts = refreshParts(request);
        // 取并校验 Redis 会话（含字段完整性、未过期）
        Map<String, String> session = session(parts[0]);
        IdentityUser user = checkUser(session.get("userId"), session.get("authVersion"));
        String csrf = cookieSessionWriter.read(request, "csrf_token");
        // 生成新的 secret（轮换的核心：旧 secret 用一次即作废）
        String nextSecret = cookieSessionWriter.randomToken();
        // rotate 是 Lua 原子操作：校验旧 refreshHash + csrfHash + authVersion 全部通过，
        // 才写入新 refreshHash 并把 generation+1。任一不符即返回 false（被重放/篡改/过期）
        if (csrf == null || !redisSessionStore.rotate(parts[0],
                cookieSessionWriter.digest(parts[1]), cookieSessionWriter.digest(csrf),
                user.getAuthVersion(), cookieSessionWriter.digest(nextSecret))) {
            throw error(HttpStatus.UNAUTHORIZED, "REFRESH_INVALID", "登录状态已过期，请重新登录");
        }
        // 再次核验用户状态（刷新窗口内也可能被禁用）
        checkUser(user.getPublicId(), session.get("authVersion"));
        // 用会话原本的过期时间续期，写入轮换后的新 Cookie（sid 不变，secret 换新）
        writeCookies(response, user, parts[0], nextSecret, csrf,
                Instant.ofEpochSecond(Long.parseLong(session.get("expiresAt"))));
    }

    /**
     * 退出登录：撤销 Redis 会话并清除所有身份 Cookie。
     * 兼容两种入参：优先用 refresh_token 定位会话；没有则退而用 access_token(JWT)。
     *
     * @param request  HTTP 请求
     * @param response HTTP 响应
     */
    public void logout(HttpServletRequest request, HttpServletResponse response) {
        String refresh = cookieSessionWriter.read(request, "refresh_token");
        if (refresh != null) {
            // 走 refresh_token 分支：拆出 sid 读取会话
            String[] parts = refreshParts(request);
            Map<String, String> session = redisSessionStore.read(parts[0]);
            if (!session.isEmpty()) {
                // 校验提交的 secret 摘要与会话里的 refreshHash 是否匹配，
                // 防止他人仅凭 sid 就撤销你的会话
                if (!cookieSessionWriter.same(session.get("refreshHash"),
                        cookieSessionWriter.digest(parts[1]))) throw unauthorized();
                // 退出也需通过 CSRF 绑定校验，防止被诱导跨站登出
                requireBoundCsrf(request, session);
                // 删除 Redis 会话，实现秒级强制下线
                redisSessionStore.delete(parts[0]);
            }
        } else {
            // 退而用 Access Token：从 JWT 解出 sid 定位会话
            String token = cookieSessionWriter.read(request, "access_token");
            if (token != null) {
                String sid = jwtTokenService.verify(token).getClaimAsString("sid");
                Map<String, String> session = redisSessionStore.read(sid);
                if (!session.isEmpty()) {
                    requireBoundCsrf(request, session);
                    redisSessionStore.delete(sid);
                }
            }
        }
        // 无论如何都清空浏览器侧的 access/refresh/csrf 三个 Cookie
        cookieSessionWriter.clear(response);
    }

    /**
     * 获取 CSRF Token（前端进入页面时调用）。
     * 有效登录会话恢复稳定 token；不要求旧 CSRF 正确，也不重绑或延长会话。
     *
     * @param request  HTTP 请求
     * @param response HTTP 响应
     * @return CSRF Token 值
     */
    public String csrf(HttpServletRequest request, HttpServletResponse response) {
        String existing = cookieSessionWriter.read(request, "csrf_token");
        String access = cookieSessionWriter.read(request, "access_token");
        if (access != null) {
            // 恢复只依赖有效登录身份，不要求已有 CSRF；不会修改会话摘要或有效期。
            current(request);
            String sid = jwtTokenService.verify(access).getClaimAsString("sid");
            Map<String, String> values = session(sid);
            String value = cookieSessionWriter.sessionCsrf(sid);
            if (!cookieSessionWriter.same(values.get("csrfHash"), cookieSessionWriter.digest(value))) {
                // 兼容旧随机 token 会话：已有 Cookie 正确则复用；丢失后需重新登录升级。
                requireBoundCsrf(request, values);
                return existing;
            }
            cookieSessionWriter.write(response, "csrf_token", value, false, "/",
                    Duration.between(Instant.now(), Instant.ofEpochSecond(Long.parseLong(values.get("expiresAt")))));
            return value;
        }
        // 未登录只引导随机 token。有效 refresh Cookie 仍必须先走刷新流程，
        // 不能借 CSRF 引导接口覆盖会话 token；失效的旧 Cookie 则清理后重新引导，
        // 避免浏览器永久卡在“请重新登录”状态。
        if (cookieSessionWriter.read(request, "refresh_token") != null) {
            if (hasUsableRefresh(request)) throw unauthorized();
            cookieSessionWriter.clear(response);
        }
        if (existing != null && existing.length() >= 32 && existing.length() <= 128) return existing;
        String value = cookieSessionWriter.randomToken();
        cookieSessionWriter.write(response, "csrf_token", value, false, "/",
                Duration.ofDays(authProperties.sessionDays()));
        return value;
    }

    /**
     * 判断浏览器里的 refresh Cookie 是否仍然对应当前 Redis 会话。
     * 认证数据不可用时保留 503，避免把服务端故障误判为用户会话失效。
     */
    private boolean hasUsableRefresh(HttpServletRequest request) {
        try {
            String[] parts = refreshParts(request);
            Map<String, String> values = session(parts[0]);
            return cookieSessionWriter.same(values.get("refreshHash"),
                    cookieSessionWriter.digest(parts[1]));
        } catch (BusinessException exception) {
            if (exception.getStatus().is5xxServerError()) throw exception;
            return false;
        }
    }

    /**
     * 校验"写操作"必须携带与当前会话绑定的 CSRF Token（供安全过滤器在写请求前调用）。
     *
     * @param request HTTP 请求
     */
    public void requireAccessCsrf(HttpServletRequest request) {
        // 先取出 Access Token 并解出 sid，定位其 Redis 会话
        String token = cookieSessionWriter.read(request, "access_token");
        if (token == null) throw unauthorized();
        String sid = jwtTokenService.verify(token).getClaimAsString("sid");
        // 再校验请求中的 csrf_token 是否与会话中存的 csrfHash 绑定一致
        requireBoundCsrf(request, session(sid));
    }

    /**
     * 核心 CSRF 绑定校验：请求 Cookie 里的 csrf_token 的摘要，
     * 必须等于 Redis 会话中记录的 csrfHash。
     * 即使 Access/Refresh Token 被盗，攻击者若拿不到与会话绑定的 csrf 值，也无法发起有效写操作。
     *
     * @param request HTTP 请求
     * @param session 当前会话（含 csrfHash）
     */
    private void requireBoundCsrf(HttpServletRequest request, Map<String, String> session) {
        String csrf = cookieSessionWriter.read(request, "csrf_token");
        // 用 same() 做恒定时间比较，防时序攻击
        if (csrf == null || !cookieSessionWriter.same(session.get("csrfHash"),
                cookieSessionWriter.digest(csrf))) {
            throw error(HttpStatus.FORBIDDEN, "CSRF_INVALID", "请求校验失败，请刷新页面");
        }
    }

    /**
     * 解析并拆分 refresh_token Cookie。
     * 期望格式：43位Base64URL字符 + "." + 43位Base64URL字符（即 sid.secret）。
     *
     * @param request HTTP 请求
     * @return [sid, secret] 两段
     */
    private String[] refreshParts(HttpServletRequest request) {
        String value = cookieSessionWriter.read(request, "refresh_token");
        // 用正则严格校验格式，任何偏差都视为登录状态失效
        if (value == null || !value.matches("[A-Za-z0-9_-]{43}\\.[A-Za-z0-9_-]{43}")) {
            throw error(HttpStatus.UNAUTHORIZED, "REFRESH_INVALID", "登录状态已过期，请重新登录");
        }
        // 按第一个点号切成两段，limit=2 保证 secret 内即使有点号也只切一次
        return value.split("\\.", 2);
    }

    /**
     * 读取并校验 Redis 会话的完整性与有效性。
     *
     * @param sid 会话 id
     * @return 校验通过的会话 Map
     */
    private Map<String, String> session(String sid) {
        Map<String, String> values = redisSessionStore.read(sid);
        // 会话不存在（已退出/被撤销/已过期）-> 需要重新登录
        if (values.isEmpty()) throw unauthorized();
        try {
            // 关键字段缺一不可，防止读到被破坏或不完整的会话数据
            for (String field : java.util.List.of("userId", "authVersion", "expiresAt",
                    "refreshHash", "csrfHash", "generation")) {
                if (values.get(field) == null || values.get(field).isBlank()) throw new IllegalArgumentException();
            }
            // 版本号与代际号不能为负，异常数据一律拒绝
            if (Long.parseLong(values.get("authVersion")) < 0
                    || Long.parseLong(values.get("generation")) < 0) throw new IllegalArgumentException();
            // 会话过期时间必须晚于当前时间，否则视为已失效
            if (!Instant.ofEpochSecond(Long.parseLong(values.get("expiresAt")))
                    .isAfter(Instant.now())) throw unauthorized();
            return values;
        } catch (IllegalArgumentException | java.time.DateTimeException exception) {
            // 字段无法解析等数据异常：以 503 表明是服务端会话数据问题，而非用户登录态问题
            throw error(HttpStatus.SERVICE_UNAVAILABLE, "IDENTITY_UNAVAILABLE", "会话数据暂时不可用");
        }
    }

    /**
     * 核验用户当前是否可用且版本匹配（在登录/刷新/取当前用户时反复调用，缩小竞态窗口）。
     *
     * @param publicId 用户对外公开 id
     * @param version  期望的认证版本号
     * @return 校验通过的用户实体
     */
    private IdentityUser checkUser(String publicId, String version) {
        IdentityUser user = identityUserMapper.selectOne(Wrappers.<IdentityUser>lambdaQuery()
                .eq(IdentityUser::getPublicId, publicId));
        // 用户不存在 / 非 active（被禁用） / 版本号与传入不一致（改密或被封禁后 authVersion 变化）
        // 任一成立都判定需要重新登录
        if (user == null || !"active".equals(user.getStatus())
                || !Long.toString(user.getAuthVersion()).equals(version)) throw unauthorized();
        return user;
    }

    /**
     * 把用户实体组装成返回给前端的身份信息，并附带其学习身份 id。
     *
     * @param user 用户实体
     * @return 身份信息 DTO
     */
    private IdentityResponse identity(IdentityUser user) {
        // 查询该用户绑定的学习者身份；缺失说明账号尚未完成身份初始化
        String learnerId = learnerLinkMapper.findLearnerIdByUserId(user.getId());
        return new IdentityResponse(user.getPublicId(), user.getUsername(),
                user.getDisplayName(), user.getRole(), user.getStatus(), learnerId);
    }

    /** 清除浏览器当前凭据；数据库 auth_version 由改密事务负责撤销所有设备。 */
    public void clearCookies(HttpServletResponse response) {
        cookieSessionWriter.clear(response);
    }

    /**
     * 签发 Access Token 并把三个 Cookie 写入响应。
     *
     * @param response HTTP 响应
     * @param user     用户实体
     * @param sid      会话 id
     * @param secret   Refresh Token 的密文部分（明文只下发给浏览器）
     * @param csrf     CSRF Token
     * @param expires  会话过期时间
     */
    private void writeCookies(HttpServletResponse response, IdentityUser user,
                              String sid, String secret, String csrf, Instant expires) {
        // 用会话信息签发短命 JWT（Access Token），内含 sid 与 authVersion
        String access = jwtTokenService.issue(user.getPublicId(), sid, user.getAuthVersion(), expires);
        // Access Cookie 的存活期取"剩余会话时长"与"配置的 Access 分钟数"的较小值，
        // 保证 Access Cookie 不会活得比会话本身还久
        Duration remaining = Duration.between(Instant.now(), expires);
        Duration accessAge = Duration.ofMinutes(authProperties.accessMinutes());
        if (remaining.compareTo(accessAge) < 0) accessAge = remaining;
        // access_token：HttpOnly，根路径，供浏览器自动携带做鉴权
        cookieSessionWriter.write(response, "access_token", access, true, "/", accessAge);
        // refresh_token：HttpOnly，仅限制在 /api/v1/auth 路径，缩小作用域/攻击面，值是 sid.secret
        cookieSessionWriter.write(response, "refresh_token", sid + "." + secret,
                true, "/api/v1/auth", remaining);
        // csrf_token：非 HttpOnly（httpOnly=false），因为前端 JS 需要读取它放入请求头
        cookieSessionWriter.write(response, "csrf_token", csrf, false, "/", remaining);
    }

    /**
     * 构造"需要重新登录"的 401 业务异常。
     */
    private BusinessException unauthorized() {
        return error(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请重新登录");
    }

    /**
     * 统一构造业务异常的便捷方法。
     *
     * @param status  HTTP 状态
     * @param code    业务错误码
     * @param message 提示信息
     * @return BusinessException
     */
    private BusinessException error(HttpStatus status, String code, String message) {
        return new BusinessException(status, code, message);
    }
}
