package com.example.learnweave.content.task;

import com.example.learnweave.common.BusinessException;
import com.example.learnweave.content.dto.SourceProcessingInput;
import com.example.learnweave.content.mapper.SourceMapper;
import com.example.learnweave.content.mapper.SourceMapper.Work;
import com.example.learnweave.content.processing.SourceProcessingException;
import com.example.learnweave.content.processing.SourceProcessorRegistry;
import com.example.learnweave.content.service.SourceProcessingResultService;
import com.example.learnweave.content.service.impl.SourceAcceptancePolicy;
import com.example.learnweave.content.storage.SourceFileStorage;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

@Component
public class SourceProcessingDispatcher {
    private final SourceMapper mapper;
    private final SourceFileStorage storage;
    private final SourceProcessorRegistry registry;
    private final SourceProcessingResultService results;
    private final TransactionTemplate tx;

    public SourceProcessingDispatcher(SourceMapper mapper, SourceFileStorage storage,
                                      SourceProcessorRegistry registry, SourceProcessingResultService results,
                                      PlatformTransactionManager manager) {
        this.mapper = mapper;
        this.storage = storage;
        this.registry = registry;
        this.results = results;
        this.tx = new TransactionTemplate(manager);
    }

    @Scheduled(fixedDelay = 1000)
    public void run() {
        mapper.recover();
        String token = UUID.randomUUID().toString();
        Work work = tx.execute(status -> {
            var row = mapper.next();
            return row != null && mapper.start(row.id(), token) == 1 ? row : null;
        });
        if (work == null) {
            return;
        }
        try {
            // 读取上限来自已登记大小，解析前复核正式原件的原始摘要。
            if (work.byteSize() < 1 || work.byteSize() > SourceAcceptancePolicy.MAX_BYTES) {
                throw new SourceProcessingException("INPUT_CORRUPT");
            }
            int size = Math.toIntExact(work.byteSize());
            byte[] bytes = storage.read(UUID.fromString(work.uploadId()), stream -> stream.readNBytes(size + 1));
            String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            if (bytes.length != size || !digest.equalsIgnoreCase(work.digest())) {
                throw new SourceProcessingException("INPUT_CORRUPT");
            }
            var input = new SourceProcessingInput(work.jobPublic(), work.versionPublic(),
                    work.attempt() + 1, token, work.mediaType(), work.processorVersion(),
                    work.configHash(), bytes);
            var result = registry.resolve(work.mediaType(), work.processorVersion()).process(input);
            results.publish(work, token, result);
        } catch (SourceProcessingException failure) {
            mapper.fail(work.id(), token, failure.code(), false);
        } catch (BusinessException failure) {
            mapper.fail(work.id(), token, "SOURCE_STORAGE_UNAVAILABLE", true);
        } catch (java.security.NoSuchAlgorithmException | RuntimeException failure) {
            mapper.fail(work.id(), token, "PROCESSING_UNAVAILABLE", true);
        }
    }
}