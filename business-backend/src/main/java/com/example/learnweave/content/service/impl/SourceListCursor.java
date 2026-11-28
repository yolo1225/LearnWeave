package com.example.learnweave.content.service.impl;

import com.example.learnweave.common.BusinessException;
import com.example.learnweave.identity.config.AuthProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.UUID;

/** 游标只证明分页位置和查询上下文；每页仍重新检查当前集合归属。 */
@Component
public class SourceListCursor {
    private final byte[] key;
    private final ObjectMapper json;
    public record Position(LocalDateTime linkedAt, String linkId) {}
    private record Payload(int version, String owner, String collection, int limit,
                           String linkedAt, String linkId) {}

    public SourceListCursor(AuthProperties properties, ObjectMapper json) {
        this.json = json;
        // 域隔离派生分页密钥，不把 JWT 密钥直接当作另一协议的签名输入。
        this.key = hmac(Base64.getDecoder().decode(properties.jwtSecretBase64()),
                "learnweave:source-list:v1");
    }

    public String encode(String owner, String collection, int limit, Position position) {
        String payload = Base64.getUrlEncoder().withoutPadding().encodeToString(
                json.writeValueAsBytes(new Payload(1, owner, collection, limit,
                        position.linkedAt().toString(), position.linkId())));
        return payload + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(hmac(key, payload));
    }

    public Position decode(String cursor, String owner, String collection, int limit) {
        if (cursor == null) return null;
        try {
            if (cursor.length() > 2048) throw new IllegalArgumentException();
            String[] pieces = cursor.split("\\.", -1);
            if (pieces.length != 2 || !MessageDigest.isEqual(hmac(key, pieces[0]),
                    Base64.getUrlDecoder().decode(pieces[1]))) throw new IllegalArgumentException();
            Payload data = json.readValue(Base64.getUrlDecoder().decode(pieces[0]), Payload.class);
            if (data.version() != 1 || !owner.equals(data.owner())
                    || !collection.equals(data.collection()) || data.limit() != limit
                    || !UUID.fromString(data.linkId()).toString().equals(data.linkId())) {
                throw new IllegalArgumentException();
            }
            return new Position(LocalDateTime.parse(data.linkedAt()), data.linkId());
        } catch (RuntimeException error) {
            // 不回显签名内容；失效、错配、篡改统一作为客户端游标错误。
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_CURSOR", "分页游标无效");
        }
    }

    private static byte[] hmac(byte[] key, String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("HMAC unavailable", error);
        }
    }
}
