package com.example.learnweave.content.task;

import com.example.learnweave.common.BusinessException;
import com.example.learnweave.content.mapper.SourceMapper;
import com.example.learnweave.content.storage.SourceFileStorage;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

@Component
public class SourceUploadCleanup {
    private final SourceMapper mapper;
    private final SourceFileStorage storage;
    private final TransactionTemplate tx;

    public SourceUploadCleanup(SourceMapper mapper, SourceFileStorage storage,
                               PlatformTransactionManager manager) {
        this.mapper = mapper;
        this.storage = storage;
        this.tx = new TransactionTemplate(manager);
    }

    @Scheduled(fixedDelay = 60_000)
    public void sweep() {
        for (var candidate : mapper.due()) {
            Boolean claimed = tx.execute(status -> {
                mapper.lockUsage(candidate.owner());
                return mapper.claimCleanup(candidate.id(), candidate.reservedBytes()) == 1;
            });
            if (!Boolean.TRUE.equals(claimed)) continue;
            try {
                storage.deleteCandidate(UUID.fromString(candidate.uploadId()));
                Boolean settled = tx.execute(status -> {
                    mapper.lockUsage(candidate.owner());
                    if (candidate.reservedBytes() > 0
                            && mapper.settle(candidate.owner(), candidate.reservedBytes(), 0) != 1) {
                        throw new IllegalStateException("CLEANUP_SETTLEMENT_FAILED");
                    }
                    if (mapper.finishCleanup(candidate.id(), candidate.reservedBytes()) != 1) {
                        throw new IllegalStateException("CLEANUP_STATE_CHANGED");
                    }
                    return true;
                });
                if (!Boolean.TRUE.equals(settled)) throw new IllegalStateException("CLEANUP_NOT_SETTLED");
            } catch (BusinessException failure) {
                // 只持久化稳定状态码；不记录 OSS 对象键、签名 URL 或远端异常正文。
                mapper.blockCleanup(candidate.id());
            }
        }
    }
}
