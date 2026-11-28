package com.example.learnweave.content.storage;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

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
}