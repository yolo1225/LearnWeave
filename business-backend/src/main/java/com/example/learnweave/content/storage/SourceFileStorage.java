package com.example.learnweave.content.storage;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.MediaType;

public interface SourceFileStorage {
    record UploadGrant(String method, String url, Map<String, String> headers) {}

    @FunctionalInterface
    interface ObjectReader<T> {
        T read(InputStream stream) throws IOException;
    }

    UploadGrant signPut(UUID uploadId, long byteSize, Instant expiration);
    long headSize(UUID uploadId);
    <T> T read(UUID uploadId, ObjectReader<T> reader);
    void deleteCandidate(UUID uploadId);
    void putArtifact(UUID uploadId, UUID jobId, UUID artifactId, byte[] bytes, MediaType mediaType);
    <T> T readArtifact(UUID uploadId, UUID jobId, UUID artifactId, ObjectReader<T> reader);
    void deleteArtifact(UUID uploadId, UUID jobId, UUID artifactId);
}
