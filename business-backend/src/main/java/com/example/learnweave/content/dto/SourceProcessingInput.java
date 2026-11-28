package com.example.learnweave.content.dto;
//异步处理任务的入参载体
// record 固定字段引用，但不会复制 byte[]；处理器须只读借用数组，不能据此假定深度不可变。
public record SourceProcessingInput(
        String jobId,              // 任务唯一标识，用于日志追踪、幂等判断
        String sourceVersionId,    // 源文件版本 ID，指向存储里的具体对象
        int attempt,               // 第几次尝试（重试次数），首次为 1
        String leaseToken,         // 发布时核对执行权，拒绝迟到结果；不保证外部处理只发生一次
        String mediaType,          // MIME 类型，如 text/markdown，决定走哪个处理器
        String processorVersion,   // 处理器版本号，用于结果溯源和灰度
        String configHash,         // 处理配置的哈希，配置变了则需重跑
        byte[] originalBytes) {    // 文件原始字节内容
}
