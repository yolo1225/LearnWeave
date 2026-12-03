package com.example.learnweave.content.task;

import com.example.learnweave.common.BusinessException;
import com.example.learnweave.content.mapper.SourceMapper;
import com.example.learnweave.content.mapper.SourceMapper.Work;
import com.example.learnweave.content.processing.SourceProcessingException;
import com.example.learnweave.content.service.SourceProcessingResultService;
import com.example.learnweave.content.service.impl.SourceAcceptancePolicy;
import com.example.learnweave.content.storage.SourceProcessingClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Set;
import java.util.UUID;

@Component
public class SourceProcessingDispatcher {
    private final SourceMapper mapper;
    private static final Set<String> INVALID_INPUT = Set.of("INVALID_TEXT", "EMPTY_TEXT",
            "TEXT_TOO_LARGE", "INPUT_CORRUPT");
    private final SourceProcessingClient processor;
    private final SourceProcessingResultService results;
    private final TransactionTemplate tx;

    public SourceProcessingDispatcher(SourceMapper mapper, SourceProcessingClient processor,
                                      SourceProcessingResultService results,
                                      PlatformTransactionManager manager) {
        this.mapper = mapper;
        this.processor = processor;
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
            if (work.byteSize() < 1 || work.byteSize() > SourceAcceptancePolicy.MAX_BYTES) {
                throw new SourceProcessingException("INPUT_CORRUPT");
            }
            results.publish(work, token, processor.process(work, token));
        } catch (SourceProcessingException failure) {
            mapper.fail(work.id(), token, failure.code(), false);
        } catch (BusinessException failure) {
            String code = failure.getCode();
            mapper.fail(work.id(), token, INVALID_INPUT.contains(code) ? code : "PROCESSING_UNAVAILABLE",
                    !INVALID_INPUT.contains(code));
        } catch (RuntimeException failure) {
            mapper.fail(work.id(), token, "PROCESSING_UNAVAILABLE", true);
        }
    }
}
