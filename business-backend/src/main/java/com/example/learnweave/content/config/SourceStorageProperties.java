package com.example.learnweave.content.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.net.URI;

@Validated
@ConfigurationProperties(prefix = "learnweave.source")
public record SourceStorageProperties (
    @NotBlank
    String bucket,
    @NotBlank String region,
    @NotNull
    URI endpoint) {

    @AssertTrue(message = "OSS endpoint必须为不带路径或凭据的HTTPS地址")
    public boolean isEndpointValid() {
        return endpoint != null && "https".equalsIgnoreCase(endpoint.getScheme())
                    && endpoint.getHost() != null && endpoint.getRawUserInfo() == null
                    && endpoint.getRawQuery() == null && endpoint.getRawFragment() == null
                    && (endpoint.getPath().isEmpty() || "/".equals(endpoint.getPath()));
    }
}
