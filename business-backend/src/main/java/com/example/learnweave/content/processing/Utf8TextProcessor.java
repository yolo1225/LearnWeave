package com.example.learnweave.content.processing;

import com.example.learnweave.content.dto.SourceProcessingInput;
import com.example.learnweave.content.dto.SourceProcessingResult;
import com.example.learnweave.content.dto.SourceProcessingResult.Block;
import com.example.learnweave.content.dto.SourceProcessingResult.TextLocator;
import org.springframework.stereotype.Component;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * UTF-8 文本处理器：负责处理 text/plain 和 text/markdown 格式的源文件。
 * 处理流程：严格 UTF-8 解码 → BOM 去除 → 换行符归一化 → 内容校验 → 按码点切片。
 * 无状态组件，线程安全，可并发调用。
 */
@Component
public class Utf8TextProcessor implements SourceProcessor {

    /** 处理器唯一标识，用于 SourceProcessorRegistry 路由匹配。 */
    public static final String VERSION = "utf8-text-1";

    /** 单文件最大码点数量上限（100 万），防止超大文本拖垮内存。 */
    private static final int MAX_CHARACTERS = 1_000_000;

    /** 每个文本块的码点数量（2000），即切片粒度。 */
    private static final int BLOCK_CHARACTERS = 2_000;

    /**
     * 判断当前处理器是否支持指定的媒体类型与处理器版本。
     * 仅当版本号完全匹配且媒体类型为 text/plain 或 text/markdown 时返回 true。
     *
     * @param mediaType         MIME 类型
     * @param processorVersion  处理器版本号
     * @return 是否支持
     */
    @Override
    public boolean supports(String mediaType, String processorVersion) {
        return VERSION.equals(processorVersion)
                && ("text/plain".equals(mediaType) || "text/markdown".equals(mediaType));
    }

    /**
     * 核心处理方法：将原始字节流解码、清洗、校验后，按码点切分为多个文本块。
     *
     * @param input 源文件处理输入，包含原始字节、媒体类型、任务上下文等
     * @return 处理结果，包含带定位信息的文本块列表
     * @throws SourceProcessingException 当输入不满足处理条件时抛出，携带具体错误码
     */
    @Override
    public SourceProcessingResult process(SourceProcessingInput input) {
        // 防御性二次校验：防止处理器被直接调用时绕过 Registry 路由
        if (!supports(input.mediaType(), input.processorVersion())) {
            throw new SourceProcessingException("PROCESSOR_UNAVAILABLE");
        }

        // 大小限制：拒绝空文件或超过 20MB 的原始字节，防止内存溢出
        if (input.originalBytes() == null || input.originalBytes().length > 20 * 1024 * 1024) {
            throw new SourceProcessingException("SOURCE_TOO_LARGE");
        }

        // 严格 UTF-8 解码：遇到非法字节序列直接抛异常，而非静默替换
        String text = decode(input.originalBytes());

        // 去除 UTF-8 BOM（字节顺序标记），Windows 记事本等工具可能添加
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }

        // 换行符归一化：将 Windows(\r\n) 和旧 Mac(\r) 统一为 Unix(\n)
        text = text.replace("\r\n", "\n").replace('\r', '\n');

        // 空内容校验：拒绝纯空白文本
        if (text.isBlank()) {
            throw new SourceProcessingException("EMPTY_TEXT");
        }

        // 码点数量校验：使用 codePointCount 而非 length()，
        // 确保 emoji、生僻字等增补字符（占 2 个 char）被正确计为 1 个字符
        int characters = text.codePointCount(0, text.length());
        if (characters > MAX_CHARACTERS) {
            throw new SourceProcessingException("TEXT_TOO_LARGE");
        }

        // 控制字符校验：拒绝包含非法控制字符（如 \0、\x01）的文本，
        // 仅允许换行符(\n)和制表符(\t)通过，防止二进制文件伪装成文本上传
        boolean invalidControl = text.codePoints().anyMatch(codePoint ->
                Character.isISOControl(codePoint) && codePoint != '\n' && codePoint != '\t');
        if (invalidControl) {
            throw new SourceProcessingException("INVALID_TEXT");
        }

        // 按码点切片：使用 offsetByCodePoints 确保切片边界落在完整码点上，
        // 绝不会将 emoji 等增补字符拆成两半
        List<Block> blocks = new ArrayList<>();
        int startCodePoint = 0;  // 当前块的起始码点位置（用于 TextLocator 定位）
        int startOffset = 0;     // 当前块在 String 中的起始索引（代码单元位置）

        while (startCodePoint < characters) {
            // 当前块长度：取 BLOCK_CHARACTERS 和剩余码点数的较小值
            int length = Math.min(BLOCK_CHARACTERS, characters - startCodePoint);
            // 从 startOffset 开始跳过 length 个码点，返回对应的代码单元索引
            int endOffset = text.offsetByCodePoints(startOffset, length);
            int ordinal = blocks.size();  // 块序号，从 0 开始

            // 构建文本块：包含块 ID、序号、文本内容和码点范围定位信息
            blocks.add(new Block("block-" + ordinal, ordinal,
                    text.substring(startOffset, endOffset),
                    new TextLocator(startCodePoint, startCodePoint + length)));

            // 移动到下一个块的起始位置
            startOffset = endOffset;
            startCodePoint += length;
        }

        // 组装处理结果：透传任务上下文（jobId、leaseToken 等），
        // 支持下游写入结果时的幂等校验和租约校验
        return new SourceProcessingResult("source-processing-1", input.jobId(),
                input.sourceVersionId(), input.attempt(), input.leaseToken(),
                VERSION, input.configHash(), blocks);
    }

    /**
     * 严格 UTF-8 解码：使用 CharsetDecoder 的 REPORT 模式，
     * 遇到非法字节序列或不可映射字符时直接抛出 CharacterCodingException，
     * 而非使用 new String(bytes, UTF_8) 的静默替换行为。
     *
     * @param bytes 原始字节数组
     * @return 解码后的字符串
     * @throws SourceProcessingException 解码失败时抛出 INVALID_TEXT
     */
    private String decode(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)        // 非法字节序列 → 报错
                    .onUnmappableCharacter(CodingErrorAction.REPORT)   // 不可映射字符 → 报错
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException exception) {
            throw new SourceProcessingException("INVALID_TEXT");
        }
    }
}