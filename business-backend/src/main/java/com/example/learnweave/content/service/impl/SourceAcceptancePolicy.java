package com.example.learnweave.content.service.impl;

import com.example.learnweave.common.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import com.example.learnweave.platform.PlatformConfigService;

/**
 * 源文件受理策略：负责上传前的声明校验与上传后的实物核验。
 * 无状态组件，线程安全，可并发调用。
 */
@Component
public class SourceAcceptancePolicy {

    /** 最大可处理输入属于部署硬上限；实际每种格式限额来自上传登记的配置快照。 */
    public static final long MAX_BYTES = 200L * 1024 * 1024;

    /**
     * 识别出的文件格式信息。
     *
     * @param format    业务侧使用的格式标识，如 txt、markdown
     * @param mediaType 对应的 MIME 类型，如 text/plain
     */
    public record Format(String format, String mediaType) {}

    /**
     * 实物核验结果。
     *
     * @param byteSize  实际读取到的字节数
     * @param rawSha256 文件内容的 SHA-256 十六进制指纹，用于去重与完整性校验
     */
    public record VerifiedObject(long byteSize, String rawSha256) {}

    /**
     * 上传前的声明校验：仅根据前端提供的文件名与声明大小做判断，不读取文件内容。
     *
     * @param fileName 原始文件名
     * @param byteSize 前端声明的文件字节数
     * @return 识别出的格式信息
     * @throws BusinessException 文件名非法、大小越界或格式不受支持时抛出
     */
    public Format validateDeclaration(String fileName, long byteSize) {
        return validateDeclaration(fileName, byteSize,
                new PlatformConfigService.Snapshot(0, false, 50L * 1024 * 1024,
                        20L * 1024 * 1024, "vlm", 5, false));
    }

    public Format validateDeclaration(String fileName, long byteSize, PlatformConfigService.Snapshot config) {
        // 文件名安全校验：非空、长度上限、禁止路径分隔符、禁止控制字符
        // 使用 codePointCount 而非 length，正确处理 emoji 等代理对字符
        if (fileName == null || fileName.isBlank()

                || fileName.codePointCount(0, fileName.length()) > 200
                || fileName.contains("/") || fileName.contains("\\")
                || fileName.codePoints().anyMatch(Character::isISOControl)) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "INVALID_FILENAME", "文件名不合法");
        }
        // 声明大小必须为正数
        if (byteSize <= 0) {
            throw sizeMismatch();
        }
        // 具体上限来自配置修订，部署绝对上限只用于阻止超大流。
        String lower = fileName.toLowerCase(Locale.ROOT);
        long limit = lower.endsWith(".pdf") ? config.pdfMaxFileBytes() : config.textMaxFileBytes();
        if (byteSize > limit) {
            throw new BusinessException(HttpStatus.PAYLOAD_TOO_LARGE,
                    "SOURCE_TOO_LARGE", "文件超过允许大小");
        }

        // 扩展名白名单匹配，使用 Locale.ROOT 避免特定语言环境下的字符转换异常
        if (lower.endsWith(".pdf")) {
            if (!config.pdfEnabled() || !config.mineruKeyConfigured()) throw unsupported();
            return new Format("pdf", "application/pdf");
        }
        if (lower.endsWith(".txt")) {
            return new Format("txt", "text/plain");
        }
        if (lower.endsWith(".md") || lower.endsWith(".markdown")) {
            return new Format("markdown", "text/markdown");
        }
        throw unsupported();
    }

    /**
     * 上传后的实物核验：读取文件流，校验魔数、真实大小，并计算 SHA-256 指纹。
     * 采用流式处理，内存占用恒定，不会因文件过大而膨胀。
     *
     * @param stream       文件输入流，由调用方提供，方法内部不关闭
     * @param expectedSize 期望的文件字节数（建议来自 headSize 的实际查询结果）
     * @return 核验结果，包含实际字节数与内容指纹
     * @throws IOException       流读取失败
     * @throws BusinessException 大小不符或格式不受支持
     */
    public VerifiedObject inspect(InputStream stream, long expectedSize) throws IOException {
        return inspect(stream, expectedSize, null);
    }

    public VerifiedObject inspect(InputStream stream, long expectedSize, Format format) throws IOException {
        return inspect(stream, expectedSize, format,
                new PlatformConfigService.Snapshot(0, false, 50L * 1024 * 1024,
                        20L * 1024 * 1024, "vlm", 5, false));
    }

    public VerifiedObject inspect(InputStream stream, long expectedSize, Format format,
                                  PlatformConfigService.Snapshot config) throws IOException {
        // 期望大小本身也要在合法区间内，防止调用方传入异常值
        long configuredLimit = format == null || "pdf".equals(format.format())
                ? config.pdfMaxFileBytes() : config.textMaxFileBytes();
        if (expectedSize <= 0 || expectedSize > MAX_BYTES || expectedSize > configuredLimit) {
            throw sizeMismatch();
        }
        // 读取文件头最多 8 字节，用于魔数识别
        byte[] prefix = stream.readNBytes((int) Math.min(expectedSize, 8));
        String signature = HexFormat.of().formatHex(prefix);
        if (format != null && "pdf".equals(format.format())) {
            if (!signature.startsWith("255044462d")) throw unsupported();
            return digestRemainder(stream, expectedSize, prefix);
        }
        // 魔数黑名单：拦截伪装成 txt/md 的二进制文件
        // 255044462d = %PDF- ；89504e470d0a1a0a = PNG ；ffd8ff = JPEG ；504b0304 = ZIP 家族
        if (signature.startsWith("255044462d") || signature.startsWith("89504e470d0a1a0a")

                || signature.startsWith("ffd8ff") || signature.startsWith("504b0304")) {
            throw unsupported();
        }
        // 初始化摘要算法，先把已读取的文件头纳入计算
        return digestRemainder(stream, expectedSize, prefix);
    }

    private VerifiedObject digestRemainder(InputStream stream, long expectedSize, byte[] prefix) throws IOException {
        MessageDigest digest = sha256();
        digest.update(prefix);
        long total = prefix.length;
        // 以 8KB 缓冲区流式读取剩余内容，单次遍历同时完成指纹计算与字节计数
        byte[] buffer = new byte[8192];
        while (total < expectedSize) {
            int count = stream.read(buffer, 0, (int) Math.min(buffer.length, expectedSize - total));
            // 流提前结束，说明实际文件比声明的小
            if (count < 0) {
                throw sizeMismatch();
            }
            digest.update(buffer, 0, count);
            total += count;
        }
        // 尾部检查：若流中仍有数据，说明实际文件比声明的大，存在截断/走私风险
        if (stream.read() != -1) {
            throw sizeMismatch();
        }
        return new VerifiedObject(total, HexFormat.of().formatHex(digest.digest()));
    }

    /**
     * 获取 SHA-256 摘要实例。
     * SHA-256 是 JDK 标准算法，理论上不会缺失，此处仅做受检异常的包装。
     */
    private MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable");
        }
    }

    /** 构造"文件大小与登记不符"异常，统一错误码与文案。 */
    private BusinessException sizeMismatch() {
        return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY,
                "SOURCE_SIZE_MISMATCH", "文件大小与登记不符");
    }

    /** 构造"格式不支持"异常，统一错误码与文案。 */
    private BusinessException unsupported() {
        return new BusinessException(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "UNSUPPORTED_SOURCE_FORMAT", "当前文件格式未在平台配置中启用");
    }
}
