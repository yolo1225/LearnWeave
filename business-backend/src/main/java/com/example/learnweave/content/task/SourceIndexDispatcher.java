package com.example.learnweave.content.task;
import com.example.learnweave.content.service.SourceIndexService;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class SourceIndexDispatcher {
    private final SourceIndexService service;
    public SourceIndexDispatcher(SourceIndexService service){this.service=service;}
    @Scheduled(fixedDelay=5000)
    public void run(){
        try (var ignored = MDC.putCloseable("requestId", UUID.randomUUID().toString())) {
            service.tick();
        }
    }
}
