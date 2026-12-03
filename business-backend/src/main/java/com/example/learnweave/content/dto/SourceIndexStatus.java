package com.example.learnweave.content.dto;

/** 公开摘要刻意不含执行凭据、物理索引名和正文清单。 */
public record SourceIndexStatus(String buildId, String state, String parsingRevisionId,
                               int chunkCount, String failureCode, boolean retryable) {}
