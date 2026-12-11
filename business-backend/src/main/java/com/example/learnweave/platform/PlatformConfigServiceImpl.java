package com.example.learnweave.platform;

import com.example.learnweave.common.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.ResultSetExtractor;

@Service
public class PlatformConfigServiceImpl implements PlatformConfigService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final PlatformSecretCipher cipher;
    private final TransactionTemplate tx;

    public PlatformConfigServiceImpl(JdbcTemplate jdbc, ObjectMapper json, PlatformSecretCipher cipher,
                                     PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.json = json;
        this.cipher = cipher;
        this.tx = new TransactionTemplate(transactionManager);
    }

    @Override
    public Snapshot current(String actorId) {
        return tx.execute(status -> {
            Long version = jdbc.query("SELECT version FROM platform_config_head WHERE id=1 FOR UPDATE",
                    rows -> rows.next() ? rows.getLong(1) : null);
            if (version == null || version == 0) {
                // 首次初始化由真实管理员读取时完成，避免迁移时假定账号已创建。
                writeRevision(actorId, 1, defaults(), null, "unchanged", List.of("initial"), "初始化配置");
                version = 1L;
            }
            return load(version);
        });
    }

    @Override
    public Snapshot effective() {
        Long version = jdbc.query("SELECT version FROM platform_config_head WHERE id=1",
                rows -> rows.next() ? rows.getLong(1) : null);
        return version == null || version == 0
                ? new Snapshot(0, false, 50L * 1024 * 1024, 20L * 1024 * 1024, "vlm", 5, false)
                : load(version);
    }

    @Override
    public Snapshot version(long version) {
        if (version == 0) return new Snapshot(0, false, 50L * 1024 * 1024, 20L * 1024 * 1024, "vlm", 5, false);
        return load(version);
    }

    @Override
    public Snapshot update(String actorId, Change change) {
        validate(change);
        return tx.execute(status -> {
            Long current = jdbc.query("SELECT version FROM platform_config_head WHERE id=1 FOR UPDATE",
                    rows -> rows.next() ? rows.getLong(1) : null);
            if (current == null || current == 0) {
                writeRevision(actorId, 1, defaults(), null, "unchanged", List.of("initial"), "初始化配置");
                current = 1L;
            }
            if (change.expectedVersion() != current) throw conflict();
            // 未填写密钥表示沿用密钥引用；密钥永不进入 config_json 或审计差异。
            var configNode = json.createObjectNode()
                    .put("pdfEnabled", change.pdfEnabled())
                    .put("pdfMaxFileBytes", change.pdfMaxFileBytes())
                    .put("textMaxFileBytes", change.textMaxFileBytes())
                    .put("mineruModelVersion", change.mineruModelVersion())
                    .put("topK", change.topK());
            configNode.set("pdfLimits", json.valueToTree(change.pdfLimits()));
            byte[] config = json.writeValueAsBytes(configNode);
            String token = change.mineruApiKey() == null || change.mineruApiKey().isBlank()
                    ? null : change.mineruApiKey().trim();
            if (token != null) {
                try { cipher.encrypt(token); }
                catch (IllegalStateException unavailable) {
                    throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,
                            "PLATFORM_SECRET_KEY_UNAVAILABLE", "服务端加密配置未就绪");
                }
            }
            writeRevision(actorId, current + 1, config, token, token == null ? "unchanged" : "rotated",
                    List.of("pdfEnabled", "pdfMaxFileBytes", "textMaxFileBytes", "mineruModelVersion", "topK", "pdfLimits"),
                    change.reason() == null ? "" : change.reason().substring(0, Math.min(500, change.reason().length())));
            return load(current + 1);
        });
    }

    @Override
    public List<Snapshot> history() {
        List<Long> versions = jdbc.query("SELECT version FROM platform_config_revisions ORDER BY version DESC LIMIT 50",
                (rows, row) -> rows.getLong(1));
        List<Snapshot> result = new ArrayList<>();
        for (Long version : versions) result.add(load(version));
        return List.copyOf(result);
    }

    @Override
    public String mineruApiKey(long version) {
        byte[] nonce = jdbc.queryForObject("SELECT nonce FROM platform_config_secrets WHERE revision_id=(SELECT id FROM platform_config_revisions WHERE version=?) AND secret_name='mineru.apiToken'",
                byte[].class, version);
        byte[] ciphertext = jdbc.queryForObject("SELECT ciphertext FROM platform_config_secrets WHERE revision_id=(SELECT id FROM platform_config_revisions WHERE version=?) AND secret_name='mineru.apiToken'",
                byte[].class, version);
        return cipher.decrypt(nonce, ciphertext);
    }

    private void writeRevision(String actor, long version, byte[] config, String token,
                               String secretAction, List<String> changed, String reason) {
        jdbc.update("INSERT INTO platform_config_revisions(public_id,version,config_json,created_by,created_at) VALUES(?,?,?,?,UTC_TIMESTAMP(6))",
                UUID.randomUUID().toString(), version, new String(config, java.nio.charset.StandardCharsets.UTF_8), actor);
        long revisionId = jdbc.queryForObject("SELECT id FROM platform_config_revisions WHERE version=?", Long.class, version);
        if (token != null) {
            var encrypted = cipher.encrypt(token);
            jdbc.update("INSERT INTO platform_config_secrets(revision_id,secret_name,nonce,ciphertext,created_at) VALUES(?,?,?,?,UTC_TIMESTAMP(6))",
                    revisionId, "mineru.apiToken", encrypted.nonce(), encrypted.ciphertext());
        } else if (version > 1) {
            jdbc.update("INSERT INTO platform_config_secrets(revision_id,secret_name,nonce,ciphertext,created_at) " +
                            "SELECT ?,secret_name,nonce,ciphertext,UTC_TIMESTAMP(6) FROM platform_config_secrets " +
                            "WHERE revision_id=(SELECT id FROM platform_config_revisions WHERE version=?)",
                    revisionId, version - 1);
        }
        // 单例由迁移建立；初始化也更新它，持有同一行锁串行化并发管理员。
        if (jdbc.update("UPDATE platform_config_head SET revision_id=?,version=? WHERE id=1", revisionId, version) != 1) {
            throw new IllegalStateException("PLATFORM_CONFIG_HEAD_MISSING");
        }
        jdbc.update("INSERT INTO platform_config_audit(revision_id,actor_id,changed_keys,secret_action,reason,created_at) VALUES(?,?,?,?,?,UTC_TIMESTAMP(6))",
                revisionId, actor, json.writeValueAsString(changed), secretAction, reason);
    }

    private Snapshot load(long version) {
        Long revisionId = jdbc.queryForObject("SELECT id FROM platform_config_revisions WHERE version=?", Long.class, version);
        String config = jdbc.queryForObject("SELECT CAST(config_json AS CHAR) FROM platform_config_revisions WHERE id=?",
                String.class, revisionId);
        JsonNode value = json.readTree(config);
        Boolean configured = jdbc.query("SELECT 1 FROM platform_config_secrets WHERE revision_id=? AND secret_name='mineru.apiToken'",
                (ResultSetExtractor<Boolean>) rs -> rs.next(), revisionId);
        return new Snapshot(version, value.path("pdfEnabled").asBoolean(), value.path("pdfMaxFileBytes").asLong(),
                value.path("textMaxFileBytes").asLong(), value.path("mineruModelVersion").asString("vlm"),
                value.path("topK").asInt(5), configured,
                value.has("pdfLimits") ? json.treeToValue(value.path("pdfLimits"), PdfProcessingLimits.class)
                        : PdfProcessingLimits.defaults(value.path("pdfMaxFileBytes").asLong()));
    }

    private byte[] defaults() {
        return json.writeValueAsBytes(json.createObjectNode().put("pdfEnabled", false)
                .put("pdfMaxFileBytes", 50L * 1024 * 1024).put("textMaxFileBytes", 20L * 1024 * 1024)
                .put("mineruModelVersion", "vlm").put("topK", 5));
    }

    private void validate(Change value) {
        if (value.expectedVersion() < 1 || value.pdfMaxFileBytes() < 1024 * 1024L
                || value.pdfMaxFileBytes() > 200_000_000L
                || value.textMaxFileBytes() < 1 || value.textMaxFileBytes() > 20L * 1024 * 1024
                || value.topK() < 1 || value.topK() > 20
                || (value.reason() != null && value.reason().length() > 500)
                || value.mineruModelVersion() == null || !value.mineruModelVersion().matches("[a-zA-Z0-9._-]{1,64}")) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_PLATFORM_CONFIG", "配置值超出允许范围");
        }
        if (value.pdfLimits() == null || value.pdfLimits().maxInputBytes() != value.pdfMaxFileBytes()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_PLATFORM_CONFIG", "PDF 执行与上传的大小上限必须一致");
        }
        if (value.pdfEnabled()) {
            boolean supplied=value.mineruApiKey()!=null&&!value.mineruApiKey().isBlank();
            if(!supplied&&!effective().mineruKeyConfigured()) throw new BusinessException(HttpStatus.CONFLICT,
                    "MINERU_NOT_CONFIGURED","请先配置 MinerU API 密钥再启用 PDF");
            if(!supplied) {
                try { cipher.encrypt("configuration-readiness-check"); }
                catch(IllegalStateException unavailable) { throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,
                        "PLATFORM_SECRET_KEY_UNAVAILABLE","服务端加密配置未就绪"); }
            }
        }
        if (value.mineruApiKey() != null && value.mineruApiKey().length() > 2048) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_PLATFORM_CONFIG", "MinerU 密钥格式无效");
        }
    }

    private BusinessException conflict() {
        return new BusinessException(HttpStatus.CONFLICT, "PLATFORM_CONFIG_VERSION_CONFLICT", "配置已被其他管理员更新，请刷新后重试");
    }
}
