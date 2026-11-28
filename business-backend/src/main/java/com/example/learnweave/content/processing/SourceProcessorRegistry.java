package com.example.learnweave.content.processing;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 源文件处理器注册表：负责根据媒体类型与处理器版本，解析出唯一匹配的处理器实例。
 * 无状态组件，线程安全，可并发调用。
 */
@Component
public class SourceProcessorRegistry {

    /** 容器中所有已注册的处理器实例，构造后不可变。 */
    private final List<SourceProcessor> processors;

    /**
     * 构造器注入：Spring 会自动收集容器中所有 SourceProcessor 类型的 Bean 并注入。
     * 使用 List.copyOf 做防御性拷贝，确保内部列表不可变，防止外部篡改。
     *
     * @param processors 容器中所有 SourceProcessor 实现类的实例列表
     */
    public SourceProcessorRegistry(List<SourceProcessor> processors) {
        this.processors = List.copyOf(processors);
    }

    /**
     * 根据媒体类型与处理器版本，解析出唯一匹配的处理器。
     *
     * @param mediaType         MIME 类型，如 text/plain、text/markdown
     * @param processorVersion  处理器版本号，用于区分同一格式的不同处理逻辑
     * @return 唯一匹配的处理器实例
     * @throws SourceProcessingException 无匹配处理器（PROCESSOR_UNAVAILABLE）
     *                                   或匹配到多个处理器（PROCESSOR_AMBIGUOUS）时抛出
     */
    public SourceProcessor resolve(String mediaType, String processorVersion) {
        // 遍历所有已注册的处理器，筛选出支持当前媒体类型与版本的处理器
        List<SourceProcessor> matched = processors.stream()
                .filter(processor -> processor.supports(mediaType, processorVersion))
                .toList();

        // 无匹配处理器：说明当前格式或版本尚未被任何处理器支持
        if (matched.isEmpty()) {
            throw new SourceProcessingException("PROCESSOR_UNAVAILABLE");
        }

        // 匹配到多个处理器：说明处理器注册存在冲突，无法确定使用哪一个
        if (matched.size() != 1) {
            throw new SourceProcessingException("PROCESSOR_AMBIGUOUS");
        }

        // 唯一匹配，返回该处理器
        return matched.getFirst();
    }
}