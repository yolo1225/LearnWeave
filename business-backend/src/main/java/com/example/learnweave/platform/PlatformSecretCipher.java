package com.example.learnweave.platform;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.SecureRandom;
import java.util.Base64;

/** 使用部署环境中的 AES-256 主密钥加密供应商凭据；密钥本身不进数据库。 */
@Component
public class PlatformSecretCipher {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final String encodedKey;

    public PlatformSecretCipher(@Value("${learnweave.platform-config.encryption-key:}") String encodedKey) {
        this.encodedKey = encodedKey;
    }

    public record Encrypted(byte[] nonce, byte[] ciphertext) {}

    public String decrypt(byte[] nonce, byte[] ciphertext) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key(), "AES"), new GCMParameterSpec(128, nonce));
            return new String(cipher.doFinal(ciphertext), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception error) {
            throw new IllegalStateException("PLATFORM_SECRET_DECRYPTION_FAILED", error);
        }
    }

    public Encrypted encrypt(String value) {
        try {
            byte[] key = key();
            byte[] nonce = new byte[12];
            RANDOM.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            return new Encrypted(nonce, cipher.doFinal(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("PLATFORM_SECRET_ENCRYPTION_FAILED", error);
        }
    }

    private byte[] key() {
        byte[] key = Base64.getDecoder().decode(encodedKey);
        if (key.length != 32) throw new IllegalStateException("PLATFORM_SECRET_KEY_UNAVAILABLE");
        return key;
    }
}
