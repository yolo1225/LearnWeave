package com.example.learnweave.common;

import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;

import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {
    public static final String ERROR_CODE_ATTRIBUTE = ApiExceptionHandler.class.getName() + ".errorCode";
    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    // Keep the Throwable: the logging backend renders stack frames, causes and suppressed errors.
    private void logFailure(Exception error, HttpServletRequest request) {
        Object value = request.getAttribute(RequestIdFilter.ATTRIBUTE_NAME);
        String requestId = value instanceof String id ? id : "unknown";
        log.error("request_failed requestId={} errorType={}", requestId,
                error.getClass().getName(), error);
    }

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusinessException(
            BusinessException exception,
            HttpServletRequest request
    ) {
        Object value = request.getAttribute(RequestIdFilter.ATTRIBUTE_NAME);
        String requestId = value instanceof String id ? id : "unknown";
        ApiError error = new ApiError(exception.getCode(), exception.getMessage(), exception.getDetails());
        request.setAttribute(ERROR_CODE_ATTRIBUTE, exception.getCode());
        return ResponseEntity.status(exception.getStatus())
                .body(ApiResponse.failure(requestId, error));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleBodyValidation(
            MethodArgumentNotValidException exception,
            HttpServletRequest request
    ) {
        Map<String, String> details = new LinkedHashMap<>();
        exception.getBindingResult().getFieldErrors().forEach(error ->
                details.putIfAbsent(
                        error.getField(),
                        error.getDefaultMessage() == null ? "invalid value" : error.getDefaultMessage()
                )
        );
        return errorResponse(request, HttpStatus.UNPROCESSABLE_ENTITY,"VALIDATION_ERROR", "Request validation failed", details);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleConstraintViolation(
            ConstraintViolationException exception,
            HttpServletRequest request
    ) {
        Map<String, String> details = new LinkedHashMap<>();
        exception.getConstraintViolations().forEach(violation ->
                details.putIfAbsent(violation.getPropertyPath().toString(), violation.getMessage())
        );
        return errorResponse(request, HttpStatus.UNPROCESSABLE_ENTITY,"VALIDATION_ERROR", "Request validation failed", details);
    }

    private ResponseEntity<ApiResponse<Void>> errorResponse(
            HttpServletRequest request,
            HttpStatus status,
            String code,
            String message,
            Map<String, String> details
    ) {
        request.setAttribute(ERROR_CODE_ATTRIBUTE, code);
        Object value = request.getAttribute(RequestIdFilter.ATTRIBUTE_NAME);
        String requestId = value instanceof String id ? id : "unknown";
        ApiError error = new ApiError(code, message, details);
        return ResponseEntity.status(status)
                .body(ApiResponse.failure(requestId, error));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleUnreadableBody(
            HttpMessageNotReadableException exception,
            HttpServletRequest request
    ){
        return errorResponse(
                request,
                HttpStatus.BAD_REQUEST,
                "INVALID_REQUEST",
                "请求体缺失或JSON格式错误",
                null
        );
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MissingRequestHeaderException.class})
    public ResponseEntity<ApiResponse<Void>> handleInvalidParameter(Exception exception, HttpServletRequest request) {
        // UUID、必需请求头等协议错误不能落到通用 500 分支。
        return errorResponse(request, HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "请求参数不符合接口约定", null);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexceptedException(
            Exception exception,
            HttpServletRequest request
    )
    {
        logFailure(exception, request);
        return errorResponse(
                request,
                HttpStatus.INTERNAL_SERVER_ERROR,
                "INTERNAL_ERROR",
                "服务暂时异常，请稍后重试",
                null
        );
    }

    //consumes 不匹配由MVC抛出
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMediaType(HttpMediaTypeNotSupportedException exception,HttpServletRequest request){
        return errorResponse(request,HttpStatus.UNSUPPORTED_MEDIA_TYPE,"INVALID_REQUEST","请发送JSON请求",null);
    }

    @ExceptionHandler(JwtException.class)
    public ResponseEntity<ApiResponse<Void>> handleJwt(JwtException exception,HttpServletRequest request){
        return errorResponse(request,HttpStatus.UNAUTHORIZED,"AUTH_REQUIRED","请重新登录",null);
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ApiResponse<Void>> handleDatabase(DataAccessException exception,HttpServletRequest request){
        logFailure(exception, request);
        return errorResponse(request,HttpStatus.SERVICE_UNAVAILABLE,"IDENTITY_UNAVAILABLE","数据服务暂时不可用，请稍后重试",null);
    }

}
