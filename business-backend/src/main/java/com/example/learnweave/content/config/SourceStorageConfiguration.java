package com.example.learnweave.content.config;

import com.aliyun.oss.ClientBuilderConfiguration;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSClientBuilder;
import com.aliyun.oss.common.auth.CredentialsProvider;
import com.aliyun.oss.common.auth.CredentialsProviderFactory;
import com.aliyun.oss.common.comm.SignVersion;
import com.aliyuncs.exceptions.ClientException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class SourceStorageConfiguration {

    @Bean(destroyMethod = "shutdown")
    public OSS sourceOssClient(SourceStorageProperties properties) {
        ClientBuilderConfiguration configuration = new ClientBuilderConfiguration();
        configuration.setSignatureVersion(SignVersion.V4);
        configuration.setConnectionRequestTimeout(2_000);
        configuration.setConnectionTimeout(3_000);
        configuration.setSocketTimeout(10_000);
        configuration.setRequestTimeoutEnabled(true);
        configuration.setRequestTimeout(30_000);
        configuration.setMaxErrorRetry(0);
        configuration.setMaxConnections(8);
        configuration.setRedirectEnable(false);
        configuration.setCrcCheckEnabled(true);

        CredentialsProvider credentialsProvider;
        try {
            credentialsProvider =
                    CredentialsProviderFactory.newEnvironmentVariableCredentialsProvider();
        } catch (ClientException exception) {
            throw new IllegalStateException(
                    "OSS 凭据初始化失败，请检查 Java 进程的 OSS_ACCESS_KEY_ID 和 OSS_ACCESS_KEY_SECRET");
        }

        return OSSClientBuilder.create()
                .endpoint(properties.endpoint().toString())
                .region(properties.region())
                .credentialsProvider(credentialsProvider)
                .clientConfiguration(configuration)
                .build();
    }
}