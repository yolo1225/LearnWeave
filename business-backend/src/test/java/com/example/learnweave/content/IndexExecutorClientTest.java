package com.example.learnweave.content;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.example.learnweave.common.BusinessException;
import com.example.learnweave.content.config.IndexProperties;
import com.example.learnweave.content.storage.IndexExecutorClient;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import tools.jackson.databind.ObjectMapper;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IndexExecutorClientTest {
    @Test void rejectedInternalRequestLogsSafeCodeAndCorrelatesRequestId() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var receivedRequestId = new AtomicReference<String>();
        server.createContext("/internal/v1/index-tasks", exchange -> {
            receivedRequestId.set(exchange.getRequestHeaders().getFirst("X-Request-Id"));
            exchange.getRequestBody().readAllBytes();
            byte[] body = "{\"code\":\"INVALID_REQUEST\",\"detail\":\"sensitive response\"}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(400, body.length);
            try (var output = exchange.getResponseBody()) { output.write(body); }
        });
        server.start();

        var config = new IndexProperties();
        config.setEnabled(true);
        config.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
        config.setServiceToken("t".repeat(40));
        var client = new IndexExecutorClient(config, new ObjectMapper());
        Logger logger = (Logger) LoggerFactory.getLogger(IndexExecutorClient.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start(); logger.addAppender(appender);
        MDC.put("requestId", "trace-index-400");
        try {
            assertThatThrownBy(() -> client.call("POST", "/internal/v1/index-tasks", Map.of("buildId", "id")))
                    .isInstanceOfSatisfying(BusinessException.class,
                            error -> assertThat(error.getCode()).isEqualTo("INVALID_REQUEST"));
            assertThat(receivedRequestId.get()).isEqualTo("trace-index-400");
            assertThat(appender.list).singleElement().satisfies(event -> assertThat(event.getFormattedMessage())
                    .contains("status=400", "outcome=failure", "errorCode=INVALID_REQUEST", "requestId=trace-index-400")
                    .doesNotContain("sensitive response", "t".repeat(40)));
        } finally {
            MDC.clear(); logger.detachAppender(appender); appender.stop(); server.stop(0);
        }
    }
}
