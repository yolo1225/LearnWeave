package com.example.learnweave.common;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import com.example.learnweave.common.BusinessException;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Metadata only: never serialize arguments, results or exception messages. */
@Aspect
@Component
@Order(0)
public class UseCaseLoggingAspect {
    private static final Logger log = LoggerFactory.getLogger(UseCaseLoggingAspect.class);

    @Around("execution(public * com.example.learnweave.identity.service.impl.*.*(..)) || "
            + "execution(public * com.example.learnweave.content.service.impl.*.*(..))")
    public Object logUseCase(ProceedingJoinPoint point) throws Throwable {
        long started = System.nanoTime();
        String operation = point.getSignature().toShortString();
        String requestId = MDC.get("requestId");
        try {
            Object result = point.proceed();
            log.info("use_case_result operation={} outcome=success requestId={} durationMs={}", operation,
                    requestId == null ? "none" : requestId,
                    (System.nanoTime() - started) / 1_000_000);
            return result;
        } catch (Throwable error) {
            String code = error instanceof BusinessException business ? business.getCode() : "INTERNAL_ERROR";
            log.warn("use_case_result operation={} outcome=failure requestId={} errorCode={} errorType={} durationMs={}", operation,
                    requestId == null ? "none" : requestId, safeCode(code), error.getClass().getSimpleName(),
                    (System.nanoTime() - started) / 1_000_000);
            throw error;
        }
    }

    private String safeCode(String code) {
        return code != null && code.matches("[A-Z0-9_]{1,64}") ? code : "INTERNAL_ERROR";
    }
}
