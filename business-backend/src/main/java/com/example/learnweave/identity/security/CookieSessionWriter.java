package com.example.learnweave.identity.security;

import com.example.learnweave.identity.config.AuthProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;


import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Cookie 会话写入器
 * 负责生成安全随机令牌、计算哈希摘要，以及向 HTTP 响应中写入/清除安全的 Cookie。
 * 它是双 Token 机制中，服务端与浏览器 Cookie 交互的核心工具类。
 */
@Component
public class CookieSessionWriter {

    private final AuthProperties authProperties;
    // 使用密码学安全的随机数生成器，确保生成的 Token 不可预测，防止被暴力枚举
    private final SecureRandom secureRandom = new SecureRandom();

    public CookieSessionWriter(AuthProperties authProperties){
        this.authProperties = authProperties;
    }

    /**
     * 生成一个高熵的随机令牌（用于生成 Refresh Token 或 CSRF Token）
     * 生成 32 字节的强随机数，并使用 Base64 URL 安全编码（去掉末尾的 = 号），
     * 确保生成的字符串可以直接放在 URL 或 Cookie 中传输，无需额外转义。
     *
     * @return 随机生成的令牌字符串
     */
    public  String randomToken(){
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** 按会话稳定派生 CSRF，便于丢失后恢复；域前缀隔离 JWT 签名用途，不持久化明文。 */
    public String sessionCsrf(String sid) {
        try {
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(
                    Base64.getDecoder().decode(authProperties.jwtSecretBase64()), "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                    mac.doFinal(("learnweave:csrf:v1:" + sid).getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException exception) {
            throw new IllegalStateException("运行环境不支持 CSRF 派生", exception);
        }
    }

    /**
     * 计算字符串的 SHA-256 哈希摘要（十六进制格式）
     * 用于在 Redis 中存储 Refresh Token 或 CSRF Token 的哈希值，而不是明文。
     * 这样即使 Redis 数据泄露，黑客也无法拿到真实的 Token。
     *
     * @param value 原始字符串
     * @return 64 位的十六进制哈希字符串
     */
    public String digest(String value){
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("运行环境缺少SHA-256",e);
        }
    }

    /**
     * 安全地比较两个字符串是否相等（防时序攻击）
     * 使用 MessageDigest.isEqual 进行恒定时间比较，防止攻击者通过测量比较耗时来逐字节猜解 Token。
     *
     * @param a 字符串 A
     * @param b 字符串 B
     * @return 是否相等
     */
    public boolean same(String a,String b){
        return a != null && b!= null && MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8),b.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 从 HTTP 请求中读取指定名称的 Cookie 值
     *
     * @param request HTTP 请求对象
     * @param name    Cookie 名称（如 "refresh_token"）
     * @return Cookie 的值，如果不存在则返回 null
     */
    public String read(HttpServletRequest request,String name){
        if(request.getCookies() == null) return null;
        for (Cookie cookie : request.getCookies()){
            if (name.equals(cookie.getName())) return cookie.getValue();
        }
        return null;
    }

    /**
     * 向 HTTP 响应中写入一个配置了安全策略的 Cookie
     * 使用 Spring 的 ResponseCookie 构建符合现代浏览器安全标准的 Set-Cookie 头。
     *
     * @param response HTTP 响应对象
     * @param name     Cookie 名称
     * @param value    Cookie 值
     * @param httpOnly 是否禁止前端 JS 读取（防 XSS 窃取，Refresh Token 必须为 true）
     * @param path     Cookie 生效的路径（限制作用域，缩小攻击面）
     * @param maxAge   Cookie 存活时间
     */
    public void write(HttpServletResponse response, String name, String value, boolean httpOnly, String path, Duration maxAge){
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(name,value)
                .httpOnly(httpOnly).secure(authProperties.cookieSecure()).sameSite("Lax").path(path).maxAge(maxAge).build()
                .toString());
        // SameSite=Lax：允许顶层导航（如点击链接）携带 Cookie，但阻止跨站 POST 请求携带，防 CSRF
        response.setHeader(HttpHeaders.CACHE_CONTROL,"no-store");
    }

    /**
     * 清除所有身份相关的 Cookie（用户退出登录时调用）
     * 通过将 maxAge 设置为 0（Duration.ZERO），让浏览器立即删除这些 Cookie。
     * 注意：清除时的 path 必须与写入时的 path 完全一致，否则浏览器不会删除。
     *
     * @param response HTTP 响应对象
     */
    public void clear(HttpServletResponse response){
        write(response,"access_token","",true,"/",Duration.ZERO);
        write(response,"refresh_token","",true,"/api/v1/auth",Duration.ZERO);
        write(response,"csrf_token","",false,"/",Duration.ZERO);
    }
}
