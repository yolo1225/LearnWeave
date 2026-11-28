package com.example.learnweave.identity.security;

import com.example.learnweave.identity.config.AuthProperties;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Component;

import javax.crypto.spec.SecretKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

//构造JWT令牌服务，核心职责：根据配置里的密钥初始化Spring Security 的 JwtEncoder（签发）和 JwtDecoder（校验），并给解码器挂上一套自定义校验规则。
@Component
public class JwtTokenService {
    private final AuthProperties authProperties;
    private final JwtEncoder jwtEncoder;
    private final JwtDecoder jwtDecoder;
    private final Clock clock;

    @Autowired
    public JwtTokenService(AuthProperties authProperties){
        this(authProperties,Clock.systemUTC());
    }
    //包私有构造器（没有 public）：给单元测试用，可以传入一个固定的 Clock，比如 Clock.fixed(...)，这样测试过期逻辑时不用真的等时间流逝。
    JwtTokenService(AuthProperties authProperties, Clock clock){
        this.authProperties = authProperties;
        this.clock = clock;
        byte[] bytes = Base64.getDecoder().decode(authProperties.jwtSecretBase64());
        var key = new SecretKeySpec(bytes,"HmacSHA256");
        this.jwtEncoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        var decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        var timestampValidator = new JwtTimestampValidator(Duration.ZERO);
        timestampValidator.setClock(clock);
        OAuth2TokenValidator<Jwt> audienceValidator = jwt -> jwt.getAudience().contains(authProperties.audience()) ? OAuth2TokenValidatorResult.success() : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(timestampValidator,new JwtIssuerValidator(authProperties.issuer()),audienceValidator));
        this.jwtDecoder = decoder;
    }
    //签发访问令牌
    public String issue(String userId, String sessionId, long authVersion, Instant sessionExpiresAt){
        //计算过期时间，不能超过会话过期时间，如果算出来已经过期了（会话本身都快到期了），直接抛异常，不给签发。
        //关键的设计：Token 的生命周期受会话生命周期约束，防止会话已经失效了，Token 还能继续用。
        Instant now = clock.instant();
        Instant expiresAt = now.plus(authProperties.accessMinutes(), ChronoUnit.MINUTES);
        if (expiresAt.isAfter(sessionExpiresAt)) expiresAt = sessionExpiresAt;
        if (!expiresAt.isAfter(now)) throw new IllegalArgumentException("会话已过期");
        // 构建 Claims（载荷），Header 和 Signature 都不需要你手动处理，jwtEncoder.encode() 会自动帮你完成
        var claims = JwtClaimsSet.builder().issuer(authProperties.issuer()).audience(List.of(authProperties.audience())).subject(userId).issuedAt(now).expiresAt(expiresAt).id(UUID.randomUUID().toString())
                .claim("sid",sessionId).claim("ver",authVersion).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),claims)).getTokenValue();
    }

    //校验令牌并提取身份
    public  Jwt verify(String token){
        //这一步已经完成了：
        //签名验证（HS256 验签）
        //exp 过期校验
        //iss 签发者校验
        //aud 受众校验
        //（这些都是你在构造器里配置的 DelegatingOAuth2TokenValidator 做的）
        Jwt jwt = jwtDecoder.decode(token);
        //拿到会话ID
        Object sessionId = jwt.getClaims().get("sid");
        Object version = jwt.getClaims().get("ver");
        if (jwt.getSubject() == null || jwt.getSubject().isBlank() ||
        !(sessionId instanceof String sid) || sid.isBlank() ||
        !(version instanceof Long || version instanceof Integer) ||
                ((Number) version).longValue() < 0 || jwt.getIssuedAt() == null ||
        jwt.getIssuedAt().isAfter(clock.instant())|| jwt.getExpiresAt() == null || jwt.getId() == null){
            throw  new BadJwtException("必要身份字段无效");
        }
        return jwt;

    }
}
