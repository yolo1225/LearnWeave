package com.example.learnweave.content.service;

import com.example.learnweave.content.dto.SourceProcessingResult;
import com.example.learnweave.content.mapper.SourceMapper.Work;

public interface SourceProcessingResultService {
    // 只接受工作器当前持有的任务租约。
    void publish(Work work, String token, SourceProcessingResult result);
}