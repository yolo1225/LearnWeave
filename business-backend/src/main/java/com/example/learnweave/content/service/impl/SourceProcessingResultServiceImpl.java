package com.example.learnweave.content.service.impl;

import com.example.learnweave.content.dto.SourceProcessingResult;
import com.example.learnweave.content.dto.SourceProcessingResult.TextLocator;
import com.example.learnweave.content.mapper.SourceMapper;
import com.example.learnweave.content.mapper.SourceMapper.Work;
import com.example.learnweave.content.processing.SourceProcessingException;
import com.example.learnweave.content.service.SourceProcessingResultService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class SourceProcessingResultServiceImpl implements SourceProcessingResultService {
    private final SourceMapper mapper;

    public SourceProcessingResultServiceImpl(SourceMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    @Transactional
    public void publish(Work work, String token, SourceProcessingResult result) {
        int attempt = work.attempt() + 1;
        // Root lock orders publication against deletion before locking the job row.
        if (mapper.lockActiveVersion(work.versionId()) == null) return;
        // 旧工作器无法写入解析记录或更新活动指针。
        if (mapper.lockRunning(work.id(), token, attempt) == null) {
            return;
        }
        if (!"source-processing-1".equals(result.schemaVersion())
                || !work.jobPublic().equals(result.jobId())
                || !work.versionPublic().equals(result.sourceVersionId())
                || !token.equals(result.leaseToken()) || result.attempt() != attempt
                || !work.processorVersion().equals(result.processorVersion())
                || !work.configHash().equals(result.configHash())
                || result.blocks().isEmpty() || result.blocks().size() > 500) {
            throw new SourceProcessingException("INVALID_RESULT");
        }
        String revision = UUID.randomUUID().toString();
        mapper.revision(revision, work.versionId(), work.id());
        int ordinal = 0;
        int offset = 0;
        for (var block : result.blocks()) {
            int count = block.text().codePointCount(0, block.text().length());
            if (!(block.locator() instanceof TextLocator locator)
                    || block.ordinal() != ordinal || count < 1 || count > 2000
                    || offset + count > 1_000_000 || locator.startCodePoint() != offset
                    || locator.endCodePoint() != offset + count) {
                throw new SourceProcessingException("INVALID_RESULT");
            }
            mapper.block(revision, block.blockId(), ordinal++, offset, offset + count, block.text());
            offset += count;
        }
        mapper.activate(work.versionId(), revision);
        // 与正式解析发布同事务登记，重复投递由revision唯一键去重。
        mapper.indexRequest(revision);
        mapper.succeed(work.id());
    }
}
