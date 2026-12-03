package com.example.learnweave.common;

import java.io.IOException;
import java.util.UUID;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {
    public static final String ATTRIBUTE_NAME = RequestIdFilter.class.getName() + ".requestId";
    public static final String HEADER_NAME = "X-Request-Id";
    private static final Logger log = LoggerFactory.getLogger(RequestIdFilter.class);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String requestId = request.getHeader(HEADER_NAME);
        if (requestId == null || !requestId.matches("[A-Za-z0-9._-]{1,128}")) {
            requestId = UUID.randomUUID().toString();
        }
        request.setAttribute(ATTRIBUTE_NAME, requestId);
        response.setHeader(HEADER_NAME, requestId);
        String previous = MDC.get("requestId");
        MDC.put("requestId", requestId);
        long started = System.nanoTime();
        boolean failed = false;
        try {
            filterChain.doFilter(request, response);
        } catch (IOException | ServletException | RuntimeException | Error error) {
            failed = true;
            throw error;
        } finally {
            try {
                Object route = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
                // Unmatched/security-rejected URLs may contain personal data. Never log the raw URL.
                String method = request.getMethod();
                if (!method.matches("[A-Z]{1,16}")) method = "OTHER";
                int status = failed ? 500 : response.getStatus();
                Object code = request.getAttribute(ApiExceptionHandler.ERROR_CODE_ATTRIBUTE);
                String safeCode = code instanceof String value && value.matches("[A-Z0-9_]{1,64}") ? value : "none";
                log.info("http_request method={} route={} status={} outcome={} errorCode={} requestId={} durationMs={}",
                        method, route == null ? "unmapped" : route, status, status < 400 ? "success" : "failure",
                        safeCode, requestId, (System.nanoTime() - started) / 1_000_000);
            } finally {
                if (previous == null) MDC.remove("requestId");
                else MDC.put("requestId", previous);
            }
        }
    }
}
