package com.example.learnweave.content.storage;

import com.aliyun.oss.HttpMethod;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSException;
import com.aliyun.oss.model.GeneratePresignedUrlRequest;
import com.aliyun.oss.model.OSSObject;
import com.example.learnweave.common.BusinessException;
import com.example.learnweave.content.config.SourceStorageProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.UUID;
import java.io.ByteArrayInputStream;
import com.aliyun.oss.model.ObjectMetadata;
import com.aliyun.oss.model.PutObjectRequest;
import org.springframework.http.MediaType;

@Component
public class OssSourceFileStorage implements SourceFileStorage {
    private static final String CONTENT_TYPE = "application/octet-stream";
    private static final String NO_OVERWRITE = "x-oss-forbid-overwrite";
    private final OSS client;
    private final String bucket;

    public OssSourceFileStorage(OSS client, SourceStorageProperties properties) {
        this.client = client;
        this.bucket = properties.bucket();
    }

    @Override
    public UploadGrant signPut(UUID uploadId, long byteSize, Instant expiration) {
        GeneratePresignedUrlRequest request =
                new GeneratePresignedUrlRequest(bucket, key(uploadId), HttpMethod.PUT);
        request.setContentType(CONTENT_TYPE);
        request.addHeader("content-length", Long.toString(byteSize));
        request.addAdditionalHeaderName("content-length");
        request.addHeader(NO_OVERWRITE, "true");
        request.setExpiration(Date.from(expiration));
        return new UploadGrant("PUT", client.generatePresignedUrl(request).toString(),
                Map.of("Content-Type", CONTENT_TYPE, NO_OVERWRITE, "true"));
    }

    @Override
    public long headSize(UUID uploadId) {
        try {
            return client.getObjectMetadata(bucket, key(uploadId)).getContentLength();
        } catch (OSSException exception) {
            if ("NoSuchKey".equals(exception.getErrorCode())) {
                throw new BusinessException(HttpStatus.CONFLICT,
                        "UPLOAD_NOT_READY", "OSS 对象尚未可用");
            }
            throw unavailable();
        } catch (com.aliyun.oss.ClientException exception) {
            throw unavailable();
        }
    }

    @Override
    public <T> T read(UUID uploadId, ObjectReader<T> reader) {
        try (OSSObject object = client.getObject(bucket, key(uploadId))) {
            return reader.read(object.getObjectContent());
        } catch (OSSException | com.aliyun.oss.ClientException | IOException exception) {
            throw unavailable();
        }
    }

    @Override
    public void deleteCandidate(UUID uploadId) {
        try {
            client.deleteObject(bucket, key(uploadId));
        } catch (OSSException | com.aliyun.oss.ClientException exception) {
            throw unavailable();
        }
    }

    @Override
    public void putArtifact(UUID uploadId, UUID jobId, UUID artifactId, byte[] bytes, MediaType mediaType) {
        try {
            ObjectMetadata metadata = new ObjectMetadata();
            metadata.setContentLength(bytes.length);
            metadata.setContentType(mediaType.toString());
            client.putObject(new PutObjectRequest(bucket, artifactKey(uploadId, jobId, artifactId),
                    new ByteArrayInputStream(bytes), metadata));
        } catch (OSSException | com.aliyun.oss.ClientException exception) {
            throw unavailable();
        }
    }

    @Override
    public <T> T readArtifact(UUID uploadId, UUID jobId, UUID artifactId, ObjectReader<T> reader) {
        try (OSSObject object = client.getObject(bucket, artifactKey(uploadId, jobId, artifactId))) {
            return reader.read(object.getObjectContent());
        } catch (OSSException | com.aliyun.oss.ClientException | IOException exception) {
            throw unavailable();
        }
    }

    @Override
    public void deleteArtifact(UUID uploadId, UUID jobId, UUID artifactId) {
        try { client.deleteObject(bucket, artifactKey(uploadId, jobId, artifactId)); }
        catch (OSSException | com.aliyun.oss.ClientException exception) { throw unavailable(); }
    }

    private String key(UUID uploadId) {
        return "learnweave/sources/" + uploadId + "/original";
    }

    private String artifactKey(UUID uploadId, UUID jobId, UUID artifactId) {
        return "learnweave/sources/" + uploadId + "/artifacts/" + jobId + "/" + artifactId;
    }

    private BusinessException unavailable() {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,
                "SOURCE_STORAGE_UNAVAILABLE", "OSS 暂不可用");
    }
}
