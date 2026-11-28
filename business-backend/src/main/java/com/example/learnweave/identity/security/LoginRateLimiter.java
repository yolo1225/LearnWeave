package com.example.learnweave.identity.security;

import com.example.learnweave.common.BusinessException;
import com.example.learnweave.identity.config.AuthProperties;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

/**
 * 登录限流器（防暴力破解组件）
 * 基于 Redis 实现双维度（用户名 + IP）的登录失败次数限制。
 * 核心策略：同一维度在 15 分钟内失败 5 次即触发封禁。
 */
@Component
public class LoginRateLimiter {
    private final StringRedisTemplate stringRedisTemplate;
    // 用于 HMAC 加密的密钥，复用 JWT 的密钥，避免额外配置
    private final SecretKeySpec key;
    /**
     * Lua 脚本：原子性地增加失败计数并设置过期时间
     * 使用 Lua 脚本的原因：
     * 1. 保证 INCR 和 EXPIRE 的原子性，防止并发导致 EXPIRE 丢失（变成永不过期的 Key）。
     * 2. 当计数达到 5 次（触发封禁阈值）时，重置过期时间为 900 秒（15 分钟），延长封禁期。
     */
    private static final DefaultRedisScript<Long> FAILURE = new DefaultRedisScript<>("""
            local count = redis.call('INCR',KEYS[1])
            if count == 1 then redis.call('EXPIRE',KEYS[1],900) end
            if count == 5 then redis.call('EXPIRE',KEYS[1],900) end return count""",Long.class);

    public LoginRateLimiter(StringRedisTemplate stringRedisTemplate,
                            AuthProperties authProperties) {
        this.stringRedisTemplate = stringRedisTemplate;
        // 初始化 HMAC-SHA256 密钥
        key = new SecretKeySpec(Base64.getDecoder().decode(
                authProperties.jwtSecretBase64()), "HmacSHA256");
    }

    /**
     * 检查是否被限流，并返回需要等待的秒数
     * 在用户尝试登录前调用，如果返回 > 0，则直接拒绝请求，提示用户等待。
     *
     * @param username 尝试登录的用户名
     * @param ip       客户端 IP
     * @return 需要等待的秒数，0 表示未被限流
     */
     public long retryAfter(String username,String ip){
         try{
             long retry = 0;
             for(String k : keys(username,ip)){
                 String value = stringRedisTemplate.opsForValue().get(k);
                 if (value != null && Long.parseLong(value) >= 5){
                     Long ttl = stringRedisTemplate.getExpire(k);
                     retry = Math.max(retry,ttl == null ? 1: Math.max(1,ttl));
                 }
             }
             return retry;
         }catch (DataAccessException exception){
             throw unavailable();
         }
     }

    /**
     * 记录一次登录失败
     * 在用户密码错误或用户不存在时调用，增加对应维度的失败计数。
     *
     * @param username 尝试登录的用户名
     * @param ip       客户端 IP
     */
     public void failure(String username,String ip){
         try {
             for (String k : keys(username,ip)){
                 stringRedisTemplate.execute(FAILURE,List.of(k));
             }
         }catch (DataAccessException exception){
             throw unavailable();
         }
     }

    /**
     * 登录成功，清除该用户名的失败计数
     * 注意：只清除用户名维度，不清除 IP 维度。
     * 原因：防止攻击者用同一个 IP 尝试多个不同账号，成功后清除计数，导致无法限制 IP 维度的暴力破解。
     *
     * @param username 登录成功的用户名
     */
     public void success(String username){
         try {
             stringRedisTemplate.delete(userKey(username));
         }catch (DataAccessException exception){
             throw unavailable();
         }
     }

    /**
     * 生成限流相关的 Redis Key 列表（用户名维度 + IP 维度）
     * 使用 HMAC 加密用户名和 IP，防止 Redis 中的 Key 被直接读取，保护用户隐私。
     *
     * @param username 用户名
     * @param ip       客户端 IP
     * @return 包含两个维度 Key 的列表
     */
    private List<String> keys(String username,String ip){
        return List.of(userKey(username),"identity:v1:fail:ip:" + hmac("ip:" + ip));
    }

    /**
     * 生成用户名维度的 Redis Key
     *
     * @param username 用户名
     * @return 加密后的 Redis Key
     */
    private String userKey(String username){
        return "identity:v1:fail:user:" + hmac("user:" + username);
    }

    /**
     * 使用 HMAC-SHA256 对字符串进行加密
     * 作用：
     * 1. 保护隐私：Redis 中不存储明文用户名和 IP。
     * 2. 防枚举：攻击者无法通过遍历 Key 来猜测系统有哪些用户。
     *
     * @param value 待加密的字符串
     * @return 十六进制格式的加密结果
     */
    private String hmac(String value){
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        }catch (GeneralSecurityException exception){
            throw  new IllegalStateException("HMAC 初始化失败",exception);
        }


    }

    /**
     * 构造"身份服务不可用"的业务异常
     * 统一错误码和提示信息，方便前端处理。
     *
     * @return BusinessException 实例
     */
    private BusinessException unavailable(){
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,"IDENTITY_UNAVAILABLE","身份服务暂时不可用");
    }
}
