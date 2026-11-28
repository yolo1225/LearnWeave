package com.example.learnweave.content.task;

import com.example.learnweave.content.service.SourceDeletionService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Poll durable state rather than relying on an in-memory after-commit callback. */
@Component
public class SourceDeletionDispatcher {
    private final SourceDeletionService service;
    public SourceDeletionDispatcher(SourceDeletionService service) { this.service = service; }
    @Scheduled(fixedDelay = 5000)
    public void run() { service.cleanNext(); }
}
