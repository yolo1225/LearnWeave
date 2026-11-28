package com.example.learnweave.common;

import org.springframework.http.HttpStatus;

import java.util.Map;

public class BusinessException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    private final Map<String, String> details;

    /** 兼容不需要字段详情的既有调用方。 */
    public BusinessException(HttpStatus status, String code, String message) {
        this(status, code, message, null);
    }

    /** 用于输入验证等需要指出具体字段问题的业务错误。 */
    public BusinessException(HttpStatus status, String code, String message,
                             Map<String, String> details) {
        super(message);
        this.status = status;
        this.code = code;
        this.details = details == null ? null : Map.copyOf(details);
    }

    public HttpStatus getStatus() { return status; }
    public String getCode() { return code; }
    public Map<String, String> getDetails() { return details; }
}
