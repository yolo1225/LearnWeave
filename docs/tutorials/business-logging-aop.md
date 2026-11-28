# 业务日志与 AOP 实践教程

> 更新：2026-11-25。范围：`business-backend/` Java 21 / Spring Boot 4.0.9 的 M1、M2 同步 Servlet 接口。日志代码已加入工作区；验证结果见文末。旧 Python 后端仍保留，本教程不代表全平台迁移完成。

## 1. 为什么先补日志，以及 AOP 负责什么

目前注册、登录和资料集合已有 Java 代码，但原 RequestIdFilter 仅设置请求属性和响应头，Service 没有业务日志，ApiExceptionHandler 将异常转换为 JSON 后也不输出诊断信息。因此接口失败时难以判断请求是否到达 Controller、执行了哪个业务方法、异常发生在哪一行。

本切片对应 [产品需求](../requirements.md) 的 R1、R18 及 Q 系列可观测性要求，模块职责见 [模块划分](../modules.md)，关联 ID 与隐私边界见 [系统设计](../design.md) 和 [工程规范](../project-conventions.md)。不新增业务接口、数据库迁移或改变 Agent V10 契约。

AOP（面向切面编程）通过 Spring 代理在业务方法前后执行公共逻辑，适合统一记录方法执行结果和耗时。它无法看到在安全过滤器中被拒绝的请求，也不能自动证明某项业务状态已持久化，因此采用三个互补入口：

- RequestIdFilter：在安全链外建立请求 ID，最终记录方法、路由模板、HTTP 状态和耗时。
- UseCaseLoggingAspect：拦截 identity/content 的公开 Service 实现方法，记录成功或失败、操作名和耗时。
- ApiExceptionHandler：未知异常和数据库异常通过 SLF4J 输出完整 Throwable，返回原有错误协议。

这不是安全审计存储，也不包含 Python worker、跨服务任务追踪、日志平台或生产保留策略。资源发布等需要持久记录的业务事件应在对应业务切片另行实现。

AOP 与 SLF4J 是配合关系：SLF4J 的 log.info/log.error 负责输出；AOP 在统一的 Service 边界调用它。业务特有的状态变化仍在对应业务代码显式记录，AOP 不能代替具体业务事件。

## 2. 调用链与字段

请求 → RequestIdFilter → Spring Security → Controller → Service 代理（日志切面 → 事务 advice → Service）→ JSON 响应 → 请求日志 → 清理 MDC。

SLF4J 是代码使用的日志门面，Logback 是 Boot starter 默认的日志实现，不需要另装日志框架。MDC 是日志框架与当前线程绑定的上下文；放入 requestId 后，同线程所有日志都能带上它。Servlet 线程会复用，必须在 finally 中恢复原值或删除，防止串到下一次请求。

示例日志（示意值，并非性能测量）：

```text
INFO [requestId=debug-001] use_case_completed operation=AuthServiceImpl.login(..) durationMs=24
INFO [requestId=debug-001] http_request method=POST route=/api/v1/auth/login status=200 durationMs=30 outcome=completed
```

`outcome=completed` 表示过滤器链正常返回，不代表业务成功；业务是否成功看 HTTP 状态及 use_case 结果。403 可能正常返回，仍会记录 status=403。安全链提前拒绝和无匹配路由记录 `route=unmapped`，不打印原始 URL 或 query。

## 3. 加入 Boot 4 的 AOP 依赖

操作：在 `business-backend/pom.xml` 的 dependencies 中追加下面的完整 dependency 节点，保留现有依赖。版本交给当前 Boot 4.0.9 parent 管理。Boot 4 使用 AspectJ starter；不要直接照抄旧 Boot 3 教程的 starter 名称。

```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-aspectj</artifactId>
</dependency>
```

该依赖提供注解式切面支持，Boot 自动配置代理；不需要再给启动类添加 EnableAspectJAutoProxy。下载失败先检查 Maven 仓库网络和写权限，不随意替换项目 parent 版本。

## 4. 请求 ID 与访问日志

操作：替换 `business-backend/src/main/java/com/example/learnweave/common/RequestIdFilter.java`，完整代码如下。类仍在原 common 包中，Controller/错误响应读取的属性名保持不变。

```java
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
                log.info("http_request method={} route={} status={} durationMs={} outcome={}",
                        method, route == null ? "unmapped" : route,
                        failed ? 500 : response.getStatus(),
                        (System.nanoTime() - started) / 1_000_000, failed ? "failed" : "completed");
            } finally {
                if (previous == null) MDC.remove("requestId");
                else MDC.put("requestId", previous);
            }
        }
    }
}
```

Order 的最高优先级让它在 Boot 安全过滤链前执行，未登录、来源拒绝、CSRF 拒绝也有请求日志。外部 X-Request-Id 仅允许 1–128 位 ASCII 字母、数字、点、下划线和短横线，否则重新生成 UUID；它仅用于关联，不是认证凭据。不要在此头填账号、令牌或姓名。

计时使用 nanoTime，避免系统时钟校准干扰。MVC 匹配成功后使用路由模板，不记录实际路径参数；所有请求体、Cookie、Authorization、返回对象均不读取。请求抛出未处理异常时日志标记 500 后继续抛出；该值是边界观察，容器之后的错误分派可能进一步处理。当前同步接口适用；异步 Servlet/SSE 的完成时间、线程上下文传播需单独实现，不能把此耗时当作完整流式请求耗时。

## 5. Service 层 AOP

操作：新建 `business-backend/src/main/java/com/example/learnweave/common/UseCaseLoggingAspect.java`，完整代码如下。

```java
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
```

Around 的 proceed 执行原方法并原样返回结果；失败记录类别后重新抛出同一个 Throwable，不吞异常、不修改业务返回。只匹配现有两个 Service 实现包，新增模块时明确评估切点，不全包扫描 Mapper、安全组件或第三方组件。不会序列化参数、结果或异常 message。

Order(0) 使日志切面位于默认最低优先级的事务 advice 外，通常可以观察本方法事务提交失败。若调用方已有外层事务，日志中的方法完成不等于外层事务最终提交成功，不能用作持久审计。修改事务 advisor 顺序后需重新核对。

Spring AOP 基于代理，同类 this 调用、手动 new 对象以及不能代理的方法不会触发。当前测试通过真实 CollectionServiceImpl 的代理验证切点生效；独立安全链测试中的 Service 有替身，因此不能用该测试判断生产切面是否生效。

## 6. 异常边界诊断

操作：替换 `business-backend/src/main/java/com/example/learnweave/common/ApiExceptionHandler.java`，保留现有全部状态码和响应协议，完整代码如下。

```java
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
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {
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
```

这里将原始异常作为最后一个参数传给 SLF4J，Logback 才能渲染异常消息、出错行、Caused by 原因链和 Suppressed 异常。不要使用 getMessage()、toString() 或 Arrays.toString(getStackTrace()) 代替 Throwable：它们会丢失诊断结构。requestId 同时在事件消息和 MDC 中可见，便于从响应定位错误。

AOP 的 WARN 只是方法失败摘要，最终处理异常的边界输出一次完整 ERROR 堆栈。可预期的业务错误、校验失败和无效 JWT 不作为系统 ERROR 打堆栈；前端仍收到原来的通用 500/503 提示，不暴露内部异常。

完整 Throwable **不是自动脱敏**。不要把密码、Cookie、令牌、完整答案或资源正文拼入异常 message；不主动记录请求体、头、Service 参数或结果。第三方驱动异常仍可能带 SQL 或连接信息，当前尚未实现通用脱敏，日志应仅供受控开发排错。生产需要对实际异常样本验证脱敏、访问权限和保留规则，不能把完整异常宣传为已解决所有隐私问题。

### 安全链提前返回的依赖故障

ControllerAdvice 处理不到进入 Controller 之前的故障。操作：在 `business-backend/src/main/java/com/example/learnweave/identity/security/SecurityConfig.java` 的类体开头追加 logger：

```java
private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(SecurityConfig.class);
```

在 CookieAuthenticationFilter 的 DataAccessException catch 内、errors.fail 调用之前追加：

```java
log.error("authentication_dependency_failed requestId={}",
        request.getAttribute(RequestIdFilter.ATTRIBUTE_NAME), exception);
```

保留原有 503 响应和 return。这样 Redis 故障能定位到具体原因；普通 401/403 仍使用请求日志，不打印凭据或认证异常堆栈。该入口已捕获异常，MVC 不会重复记录。

## 7. 控制台配置

操作：在 `business-backend/src/main/resources/application.yaml` 的根层追加以下配置；已有 logging 节点时合并，保留其他配置。SLF4J 是日志门面，Logback 是 Boot 默认实现，MDC 将 requestId 放入当前线程日志上下文。

```yaml
logging:
  level:
    root: INFO
    com.example.learnweave: INFO
  pattern:
    level: "%5p [requestId=%X{requestId:-none}]"
```

无需把 root 改为 DEBUG。启动日志 requestId=none 正常；请求内日志的 ID 应与响应一致。IDE 控制台需要允许 INFO 和 ERROR 输出。异常是多行堆栈，后续行不会逐行重复 requestId，使用首行关联。

## 8. 自动检查与 Apifox 联调

操作：新建或替换 `business-backend/src/test/java/com/example/learnweave/common/LoggingTest.java`，完整代码如下：

```java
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
                ((jakarta.servlet.http.HttpServletResponse) res).setStatus(403);
            });
            assertThat(response.getHeader("X-Request-Id")).isEqualTo("test-123");
            assertThat(MDC.get("requestId")).isEqualTo("outer");
            assertThat(appender.list).hasSize(1);
            assertThat(appender.list.getFirst().getFormattedMessage())
                    .contains("route=/private/{id}", "status=403").doesNotContain("sentinel-secret");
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
            assertThat(appender.list.get(0).getFormattedMessage()).contains("use_case_completed");
            assertThat(appender.list.get(1).getFormattedMessage()).contains("use_case_failed", "BusinessException");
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
```

从仓库根目录运行 Java 测试：

```powershell
mvn -f business-backend/pom.xml test
```

测试覆盖安全请求元数据、非法 requestId、异常后的 MDC 清理、Service 代理成功/失败，以及未知异常和数据库异常的完整堆栈、原因链和 suppressed 信息。前端响应仍保持通用错误，不暴露内部异常。既有 AuthHttpTest 验证登录、安全链及依赖故障。本教程不运行参考 Python 后端测试。

重新启动本地 Java 后端（IDE 运行 BusinessBackendApplication，或在已配置环境变量的终端执行 `mvn -f business-backend/pom.xml spring-boot:run`）。不要把凭据写入启动命令历史。

1. Apifox 对 GET `/api/v1/auth/csrf` 加 `X-Request-Id: debug-001`，检查响应和请求日志 ID 一致。
2. 按 [登录教程](../M1/M1_账号登录.md) 完成登录，观察 Service 日志和 HTTP 状态。
3. 未登录访问 GET `/api/v1/collections` 应为 401，仍有请求日志；未进入 Service 时没有 AOP 日志正常。
4. 在专用本地测试环境模拟依赖不可用，检查控制台 ERROR、出错行和 Caused by；不要在正常使用的实例上随意停止依赖。自动测试使用替身模拟故障，不需要人为停库。
5. 没有输出时确认请求是否发往重启后的 Java 8080 实例、IDE 是否过滤日志、环境配置是否覆盖包级别。

## 9. 文档核对依据

通过 Context7 核对 [SLF4J FAQ](https://www.slf4j.org/faq.html)：Throwable 作为日志最后一个参数才能输出异常堆栈；前轮已核对 [Spring Boot 4 Logging](https://docs.spring.io/spring-boot/4.0/reference/features/logging.html) 与 [Spring AOP 代理语义](https://docs.spring.io/spring-framework/reference/core/aop/proxying.html)。

前轮 modern-web-guidance 已检索并读取 privacy 指导，其中要求 “DO scrub Personally Identifiable Information (PII) from application logs.” 本教程采用字段白名单，不主动打印原始 URL、query、请求体、头、参数和结果。完整 Throwable 仍可能包含第三方异常的敏感信息；没有实现通用自动脱敏，生产处理仍待验证。

## 10. 本轮验证记录

2026-11-25，本机 Java 21 / Maven，工作区未提交，无实现提交哈希。执行 `mvn -f business-backend/pom.xml test -q`：27 项通过、0 失败、2 项 Redis 专项跳过（共 29 项）。LoggingTest 5 项、AuthHttpTest 21 项及启动测试 1 项通过。测试实际输出安全链依赖故障的完整异常堆栈。

原始结果：`business-backend/target/logging-verification.log` 与 `business-backend/target/surefire-reports/`（本机构建产物，clean 后清除）。本教程本地链接和嵌入 Java 代码同步核对。未运行 Python 后端测试；现场 Apifox、数据库事务故障注入、生产日志脱敏与采集验收未执行。
