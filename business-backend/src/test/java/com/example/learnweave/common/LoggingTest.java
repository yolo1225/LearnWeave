package com.example.learnweave.common;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerMapping;
import com.example.learnweave.content.mapper.CollectionMapper;
import com.example.learnweave.content.service.impl.CollectionServiceImpl;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class LoggingTest {
    @Test void requestLogsSafeMetadataAndRestoresContext() throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(RequestIdFilter.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start(); logger.addAppender(appender);
        MDC.put("requestId", "outer");
        try {
            var request = new MockHttpServletRequest("GET", "/private/sentinel-secret");
            request.addHeader("X-Request-Id", "test-123");
            request.setQueryString("password=sentinel-secret");
            var response = new MockHttpServletResponse();
            new RequestIdFilter().doFilter(request, response, (req, res) -> {
                assertThat(MDC.get("requestId")).isEqualTo("test-123");
                req.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/private/{id}");
                req.setAttribute(ApiExceptionHandler.ERROR_CODE_ATTRIBUTE, "CONTENT_NOT_FOUND");
                ((jakarta.servlet.http.HttpServletResponse) res).setStatus(403);
            });
            assertThat(response.getHeader("X-Request-Id")).isEqualTo("test-123");
            assertThat(MDC.get("requestId")).isEqualTo("outer");
            assertThat(appender.list).hasSize(1);
            assertThat(appender.list.getFirst().getFormattedMessage())
                    .contains("route=/private/{id}", "status=403", "outcome=failure",
                            "errorCode=CONTENT_NOT_FOUND", "requestId=test-123")
                    .doesNotContain("sentinel-secret");
        } finally { MDC.clear(); logger.detachAppender(appender); appender.stop(); }
    }

    @Test void invalidIdAndExceptionDoNotLeakContext() {
        var request = new MockHttpServletRequest("GET", "/secret");
        request.addHeader("X-Request-Id", "injected\r\nvalue");
        var response = new MockHttpServletResponse();
        var failure = new IllegalStateException("sentinel-secret");
        try {
            assertThatThrownBy(() -> new RequestIdFilter().doFilter(request, response,
                    (req, res) -> { throw failure; })).isSameAs(failure);
            assertThat(response.getHeader("X-Request-Id")).matches("[a-f0-9-]{36}");
            assertThat(MDC.get("requestId")).isNull();
        } finally { MDC.clear(); }
    }

    @Test void actualServiceProxyLogsSuccessAndRethrowsFailureWithoutPayload() {
        var mapper = mock(CollectionMapper.class);
        when(mapper.findAllByOwner("owner")).thenReturn(List.of());
        var factory = new AspectJProxyFactory(new CollectionServiceImpl(mapper));
        factory.setProxyTargetClass(true);
        factory.addAspect(new UseCaseLoggingAspect());
        CollectionServiceImpl service = factory.getProxy();
        Logger logger = (Logger) LoggerFactory.getLogger(UseCaseLoggingAspect.class);
        var appender = new ListAppender<ILoggingEvent>(); appender.start(); logger.addAppender(appender);
        try {
            assertThat(service.listMine("owner")).isEmpty();
            var failure = new BusinessException(HttpStatus.CONFLICT, "CONFLICT", "sentinel-secret");
            when(mapper.findAllByOwner("owner")).thenThrow(failure);
            assertThatThrownBy(() -> service.listMine("owner")).isSameAs(failure);
            assertThat(appender.list).hasSize(2);
            assertThat(appender.list.get(0).getFormattedMessage()).contains("use_case_result", "outcome=success");
            assertThat(appender.list.get(1).getFormattedMessage())
                    .contains("use_case_result", "outcome=failure", "errorCode=CONFLICT", "BusinessException");
            assertThat(appender.list).allSatisfy(event -> assertThat(event.getFormattedMessage())
                    .doesNotContain("sentinel-secret", "owner"));
        } finally { logger.detachAppender(appender); appender.stop(); }
    }

    @Test void unexpectedErrorPreservesStackCauseAndSuppressedButKeepsResponseGeneric() {
        Logger logger = (Logger) LoggerFactory.getLogger(ApiExceptionHandler.class);
        var appender = new ListAppender<ILoggingEvent>(); appender.start(); logger.addAppender(appender);
        try {
            var failure = new IllegalStateException("operation failed",
                    new IllegalArgumentException("diagnostic cause"));
            failure.addSuppressed(new IllegalStateException("cleanup failed"));
            var request = new MockHttpServletRequest();
            request.setAttribute(RequestIdFilter.ATTRIBUTE_NAME, "debug-001");
            var response = new ApiExceptionHandler().handleUnexceptedException(failure, request);
            assertThat(response.getStatusCode().value()).isEqualTo(500);
            assertThat(response.getBody().requestId()).isEqualTo("debug-001");
            assertThat(response.getBody().error().message()).doesNotContain("operation failed", "diagnostic cause");
            assertThat(appender.list).hasSize(1);
            assertThat(appender.list.getFirst().getFormattedMessage())
                    .contains("requestId=debug-001", "IllegalStateException");
            assertThat(ThrowableProxyUtil.asString(appender.list.getFirst().getThrowableProxy()))
                    .contains("operation failed", "LoggingTest.java", "Caused by:",
                            "diagnostic cause", "Suppressed:", "cleanup failed");
        } finally { logger.detachAppender(appender); appender.stop(); }
    }

    @Test void databaseErrorPreservesCauseButKeepsResponseGeneric() {
        Logger logger = (Logger) LoggerFactory.getLogger(ApiExceptionHandler.class);
        var appender = new ListAppender<ILoggingEvent>(); appender.start(); logger.addAppender(appender);
        try {
            var failure = new org.springframework.dao.DataAccessResourceFailureException(
                    "database unavailable", new java.sql.SQLException("connection refused", "08001"));
            var response = new ApiExceptionHandler().handleDatabase(failure, new MockHttpServletRequest());
            assertThat(response.getStatusCode().value()).isEqualTo(503);
            assertThat(response.getBody().error().code()).isEqualTo("IDENTITY_UNAVAILABLE");
            assertThat(response.getBody().error().message()).doesNotContain("database unavailable", "connection refused");
            assertThat(appender.list).hasSize(1);
            assertThat(ThrowableProxyUtil.asString(appender.list.getFirst().getThrowableProxy()))
                    .contains("database unavailable", "Caused by: java.sql.SQLException", "connection refused");
        } finally { logger.detachAppender(appender); appender.stop(); }
    }
}
