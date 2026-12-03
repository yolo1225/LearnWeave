package com.example.learnweave.content.controller;

import com.example.learnweave.content.service.SourceImportService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/internal/v1/source-processing-inputs")
public class SourceProcessingInputController {
    private final SourceImportService service;

    public SourceProcessingInputController(SourceImportService service) {
        this.service = service;
    }

    @GetMapping("/{job}")
    public ResponseEntity<byte[]> read(@PathVariable UUID job, @RequestParam int attempt,
                                       @RequestHeader("X-Task-Token") UUID token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(service.readProcessingInput(job, attempt, token));
    }
}
