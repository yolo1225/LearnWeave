package com.example.learnweave.content.controller;

import com.example.learnweave.content.service.SourceImportService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/internal/v1")
public class SourceProcessingInputController {
    private final SourceImportService service;

    public SourceProcessingInputController(SourceImportService service) {
        this.service = service;
    }

    @GetMapping("/source-processing-inputs/{job}")
    public ResponseEntity<byte[]> read(@PathVariable UUID job, @RequestParam int attempt,
                                       @RequestHeader("X-Task-Token") UUID token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(service.readProcessingInput(job, attempt, token));
    }

    @GetMapping("/source-processing-inputs/{job}/configuration")
    public ResponseEntity<SourceImportService.ProcessingConfiguration> configuration(
            @PathVariable UUID job, @RequestParam int attempt, @RequestHeader("X-Task-Token") UUID token,
            jakarta.servlet.http.HttpServletRequest request) {
        SourceRequestPolicy.requireQueryParameters(request, "attempt");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.processingConfiguration(job, attempt, token));
    }

    @GetMapping("/source-processing-inputs/{job}/pdf")
    public ResponseEntity<byte[]> readPdf(@PathVariable UUID job, @RequestParam int attempt,
            @RequestHeader("X-Task-Token") UUID token, jakarta.servlet.http.HttpServletRequest request) {
        SourceRequestPolicy.requireQueryParameters(request, "attempt");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_PDF).body(service.readPdfProcessingInput(job, attempt, token));
    }

    @GetMapping("/source-processing-inputs/{job}/pdf-configuration")
    public ResponseEntity<SourceImportService.ProcessingConfiguration> pdfConfiguration(
            @PathVariable UUID job, @RequestParam int attempt, jakarta.servlet.http.HttpServletRequest request) {
        SourceRequestPolicy.requireQueryParameters(request, "attempt");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.pdfProcessingConfiguration(job, attempt));
    }

    @PostMapping("/pdf-review-candidates/{job}/{attempt}")
    public ResponseEntity<Void> candidate(@PathVariable UUID job, @PathVariable int attempt,
            @RequestHeader("X-Task-Token") UUID token, @RequestBody tools.jackson.databind.JsonNode body) {
        service.acceptPdfCandidate(job, attempt, token, body);
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/pdf-review-candidates/{job}/{attempt}/failure")
    public ResponseEntity<Void> pdfFailure(@PathVariable UUID job, @PathVariable int attempt,
            @RequestHeader("X-Task-Token") UUID token, @RequestBody tools.jackson.databind.JsonNode body) {
        service.failPdfTask(job, attempt, token, body);
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping(value="/source-processing-inputs/pdf-review-candidates/{job}/{attempt}/artifacts/{artifactId}",
            consumes={"image/png","image/jpeg"})
    public ResponseEntity<Void> pdfArtifact(@PathVariable UUID job, @PathVariable int attempt,
            @PathVariable UUID artifactId, @RequestHeader("X-Task-Token") UUID token,
            @RequestHeader("X-Artifact-Page") int page, @RequestHeader("X-Artifact-Width") int width,
            @RequestHeader("X-Artifact-Height") int height, @RequestHeader("X-Artifact-SHA256") String sha,
            @RequestHeader("Content-Type") String mediaType, @RequestBody byte[] bytes) {
        service.acceptPdfArtifact(job, attempt, token, artifactId, mediaType, page, width, height, sha, bytes);
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
    }
}
