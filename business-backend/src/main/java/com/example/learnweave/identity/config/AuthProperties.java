package com.example.learnweave.identity.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Base64;
import java.util.List;
import java.util.SequencedSet;

@ConfigurationProperties(prefix = "learnweave.auth")
public record AuthProperties(
        String jwtSecretBase64,
        String issuer,
        String audience,
        int accessMinutes,
        int sessionDays,
        boolean cookieSecure,
        List<String> allowedOrigins
){
    public AuthProperties{
        if (jwtSecretBase64 == null || jwtSecretBase64.isBlank()){
            throw  new IllegalArgumentException("JWT_SECRET_BASE64 未配置");
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(jwtSecretBase64);

        }catch (IllegalArgumentException exception){
            throw new IllegalArgumentException("JWT_SECRET_BASE 必须是合法Base64");
        }
        if (decoded.length < 32){
            throw new IllegalArgumentException("JWT 密钥解码后至少需要32字节");
        }

        if (issuer == null || issuer.isBlank() || audience == null || audience.isBlank()){
            throw new IllegalArgumentException("JWT issuer 和 audience 不能为空");
        }
        if (accessMinutes <= 0 || sessionDays <= 0){
            throw new IllegalArgumentException("会话有效期必须为正数");
        }
        if (allowedOrigins == null || allowedOrigins.isEmpty() || allowedOrigins.stream().anyMatch(origin -> origin == null || origin.isBlank() || origin.contains("*"))){
            throw new IllegalArgumentException("必须配置明确的允许来源，不能使用通配符");
        }
        allowedOrigins = List.copyOf(allowedOrigins);
    }

    //record 默认 toString() 会打印全部字段，显式覆盖以防意外输出密钥
    @Override
    public String toString(){
        return "AuthProperties[secret=REDACTED]";
    }

}
