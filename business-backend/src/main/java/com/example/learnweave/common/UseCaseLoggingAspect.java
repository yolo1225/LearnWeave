package com.example.learnweave.common;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
        try {
            Object result = point.proceed();
            log.info("use_case_completed operation={} durationMs={}", operation,
                    (System.nanoTime() - started) / 1_000_000);
            return result;
        } catch (Throwable error) {
            log.warn("use_case_failed operation={} durationMs={} errorType={}", operation,
                    (System.nanoTime() - started) / 1_000_000, error.getClass().getSimpleName());
            throw error;
        }
    }
}
