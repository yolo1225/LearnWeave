package com.example.learnweave.identity.security;

import com.example.learnweave.common.BusinessException;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

//核心原因就是纯 JWT 无法主动撤销。
//用户退出登录：服务端直接 DEL 掉 Redis 里对应的会话记录，Refresh Token 立刻失效。
//用户改密码/被封禁：HINCRBY 把 authVersion 加 1，所有旧版本的 Refresh Token 在 ROTATE 脚本校验时都会失败，实现秒级强制下线1。
//防重放攻击：ROTATE 脚本通过 Lua 原子操作，确保旧的 Refresh Token 用一次就作废，杜绝重放攻击
@Component
public class RedisSessionStore {
    private final StringRedisTemplate stringRedisTemplate;
    public RedisSessionStore(StringRedisTemplate stringRedisTemplate){
        this.stringRedisTemplate = stringRedisTemplate;
    }
    //定义一个 Redis Lua 脚本，用于原子性地创建会话，避免同一个会话被创建两次
    //本质上是会话状态，专门用来管理refresh token的生命周期
    private static final DefaultRedisScript<Long> CREATE = new DefaultRedisScript<>("""
            if redis.call('EXISTS', KEYS[1]) == 1 then return 0 end redis.call('HSET',
            KEYS[1],'userId',ARGV[1],'authVersion',ARGV[2],'refreshHash',ARGV[3],'csrfHash',
            ARGV[4],'generation','0','expiresAt',ARGV[5]) redis.call('EXPIREAT',KEYS[1],ARGV[5]) return 1""",Long.class);

    //在用户用旧的 Refresh Token 换取新令牌时，原子性地完成"身份校验 + 过期检查 + 换新令牌 + 版本号递增"这一整套操作，防止并发刷新和令牌重放攻击
    //令牌重放攻击：两个请求同时携带同一个旧 Refresh Token 来刷新，都通过了 ① 的校验，导致同一个旧令牌被使用了两次，生成了两套新令牌。
    private static  final DefaultRedisScript<Long> ROTATE = new DefaultRedisScript<>("""
            if redis.call('HGET',KEYS[1],'refreshHash') ~= ARGV[1] then return 0 end if redis.call(
            'HGET',KEYS[1],'csrfHash') ~= ARGV[2] then return 0 end if redis.call('HGET',KEYS[1],'authVersion')
            ~= ARGV[3] then return 0 end local expiry = redis.call('HGET',KEYS[1],'expiresAt')
            if not expiry or tonumber(expiry) <= tonumber(redis.call('TIME')[1]) then return 0 end redis.call(
            'HSET',KEYS[1],'refreshHash',ARGV[4]) redis.call('HINCRBY',KEYS[1],'generation',1) return 1""",Long.class);

    /**
     * 创建新的会话记录（登录时调用）
     * 通过 Lua 脚本保证"检查是否存在 + 写入数据 + 设置过期时间"的原子性
     *
     * @param sid         会话唯一标识（Session ID）
     * @param userId      用户 ID
     * @param version     认证版本号（用于改密码后踢人）
     * @param refreshHash Refresh Token 的哈希值（不存明文，防泄露）
     * @param csrfHash    CSRF Token 的哈希值（防跨站请求伪造）
     * @param expiresAt   会话过期时间
     */
    public void create(String sid, String userId, long version, String refreshHash, String csrfHash, Instant expiresAt){
        Long result = execute(() -> stringRedisTemplate.execute(CREATE, List.of(key(sid)),userId,Long.toString(version),
                refreshHash,csrfHash,Long.toString(expiresAt.getEpochSecond())));
    }

    /**
     * 读取会话数据（刷新令牌、校验登录态时调用）
     * 从 Redis Hash 中取出所有字段，并转成 String 类型的 Map
     *
     * @param sid 会话唯一标识
     * @return 会话数据 Map，包含 userId、authVersion、refreshHash 等字段
     */
    public Map<String,String> read(String sid){
        Map<Object,Object> raw = execute(() -> stringRedisTemplate.opsForHash().entries(key(sid)));
        Map<String,String> values = new HashMap<>();
        // Redis 返回的 key/value 可能是 Object，统一转成 String 方便上层使用
        raw.forEach((k,v) -> values.put(k.toString(),v.toString()));
        return values;
    }

    /**
     * 轮换 Refresh Token（用旧令牌换新令牌时调用）
     * 通过 Lua 脚本原子性地完成：校验旧令牌 + 检查过期 + 写入新令牌 + 代际号+1
     *
     * @param sid             会话唯一标识
     * @param oldRefreshHash  客户端提交的旧 Refresh Token 哈希（用于验证）
     * @param oldCsrfHash     客户端提交的 CSRF Token 哈希（防伪造）
     * @param version         客户端提交的认证版本号（防止改密码后旧令牌继续用）
     * @param newRefreshHash  服务端生成的新 Refresh Token 哈希（即将写入 Redis）
     * @return true=轮换成功，false=校验失败（旧令牌无效/已过期/被篡改）
     */
    public boolean rotate(String sid,String oldRefreshHash,String oldCsrfHash,long version,String newRefreshHash){
        return Long.valueOf(1).equals(execute(()-> stringRedisTemplate.execute(ROTATE,List.of(key(sid)),oldRefreshHash,oldCsrfHash,Long.toString(version),newRefreshHash)));
    }

    public void delete(String sid){
        execute(() -> stringRedisTemplate.delete(key(sid)));
    }

    /**
     * 生成 Redis Key，统一加前缀，避免和其他业务 key 冲突
     * 格式：identity:v1:session:{sid}
     *
     * @param sid 会话唯一标识
     * @return 完整的 Redis Key
     */
    private String key(String sid){
        return "identity:v1:session:" + sid;
    }

    /**
     * 统一异常处理包装器
     * 把 Redis 操作包起来，捕获 DataAccessException 并转成业务异常
     * 避免 Redis 连接失败时直接抛底层异常给上层
     *
     * @param operation 要执行的 Redis 操作
     * @return 操作结果
     */
    private <T> T execute(Supplier<T> operation){
        try{
            return operation.get();
        } catch (DataAccessException e) {
            throw unavaiable();
        }
    }

    /**
     * 构造"身份服务不可用"的业务异常
     * 统一错误码和提示信息，方便前端处理
     *
     * @return BusinessException 实例
     */
    private BusinessException unavaiable(){
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,"IDENTITY_UNAVAILABLE","身份服务暂时不可用，请稍后重试");
    }
}
