package com.example.learnweave.content.storage;

import com.example.learnweave.common.BusinessException;
import com.example.learnweave.content.config.IndexProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

@Component
public class IndexExecutorClient {
    private static final Logger log = LoggerFactory.getLogger(IndexExecutorClient.class);
    private final IndexProperties config;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NEVER).build();
    public IndexExecutorClient(IndexProperties config, ObjectMapper json) { this.config=config; this.json=json; }
    public JsonNode call(String method, String path, Object body) {
        return call(method, path, body, null);
    }
    JsonNode call(String method, String path, Object body, String taskToken) {
        String route = route(path);
        if (!config.isEnabled() || config.getServiceToken().length()<32) {
            log.warn("internal_interface method={} route={} outcome=failure errorCode=INDEX_SERVICE_NOT_CONFIGURED", method, route);
            throw unavailable("INDEX_SERVICE_NOT_CONFIGURED");
        }
        long started = System.nanoTime();
        try {
            var builder=HttpRequest.newBuilder(URI.create(config.getBaseUrl()+path)).timeout(Duration.ofSeconds(40))
                .header("Authorization","Bearer "+config.getServiceToken()).header("Content-Type","application/json");
            if (taskToken != null) builder.header("X-Task-Token", taskToken);
            String requestId = MDC.get("requestId");
            if (requestId == null || !requestId.matches("[A-Za-z0-9._-]{1,128}")) requestId = UUID.randomUUID().toString();
            builder.header("X-Request-Id", requestId);
            var request=builder.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
            var response=http.send(request,HttpResponse.BodyHandlers.ofInputStream());
            byte[] bytes;
            try(var stream=response.body()) { bytes=stream.readNBytes(8*1024*1024+1); }
            if(bytes.length>8*1024*1024) throw unavailable("INDEX_RESULT_TOO_LARGE");
            int status = response.statusCode();
            String errorCode = status < 400 ? "none" : responseCode(bytes, status);
            log.info("internal_interface method={} route={} status={} outcome={} errorCode={} requestId={} durationMs={}",
                    method, route, status, status < 400 ? "success" : "failure", errorCode, requestId,
                    (System.nanoTime() - started) / 1_000_000);
            if(status>=400) throw mappedError(status,errorCode);
            if(status>=300) throw unavailable("INDEX_EXECUTOR_REDIRECT_REJECTED");
            return json.readTree(new String(bytes,StandardCharsets.UTF_8));
        } catch(BusinessException e) { throw e; }
        catch(InterruptedException e) { Thread.currentThread().interrupt(); throw unavailable("INDEX_EXECUTOR_UNAVAILABLE"); }
        catch(Exception e) {
            log.warn("internal_interface method={} route={} outcome=failure errorCode=INDEX_EXECUTOR_UNAVAILABLE errorType={} durationMs={}",
                    method, route, e.getClass().getSimpleName(), (System.nanoTime() - started) / 1_000_000);
            throw unavailable("INDEX_EXECUTOR_UNAVAILABLE");
        }
    }
    private String responseCode(byte[] body, int status) {
        try {
            String code = json.readTree(body).path("code").asText();
            if (code.matches("[A-Z0-9_]{1,64}")) return code;
        } catch (Exception ignored) { /* 响应正文不进入日志，只使用安全的状态兜底码。 */ }
        return "INDEX_EXECUTOR_HTTP_" + status;
    }
    private BusinessException mappedError(int status, String code) {
        if (code.equals("RUNTIME_CONFIG_VERSION_CONFLICT"))
            return new BusinessException(HttpStatus.CONFLICT, code, "向量配置已变化，请刷新后核对");
        if (code.equals("EMBEDDING_TOKEN_LIMIT_TOO_SMALL"))
            return new BusinessException(HttpStatus.BAD_REQUEST, code, "输入 Token 上限不能小于当前文本分块上限");
        if (code.equals("INVALID_EMBEDDING_CONFIG"))
            return new BusinessException(HttpStatus.BAD_REQUEST, code, "向量配置不合法，请检查模型和资源限制");
        if (code.startsWith("RUNTIME_CONFIG_"))
            return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, code, "AI 配置文件暂不可读写，请检查文件权限及启动参数");
        if(status==404) return new BusinessException(HttpStatus.NOT_FOUND,code,"AI服务找不到对应任务");
        if(status==409) return new BusinessException(HttpStatus.CONFLICT,code,"AI服务拒绝了已变化的任务");
        if(status==429) return new BusinessException(HttpStatus.TOO_MANY_REQUESTS,code,"AI服务当前任务已满或额度受限");
        if(status==400||status==422) return new BusinessException(HttpStatus.BAD_REQUEST,code,"AI服务拒绝了内部请求，请检查双方接口版本");
        if(status==401||status==403) return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,code,"AI服务内部鉴权失败");
        return unavailable("INDEX_EXECUTOR_UNAVAILABLE");
    }
    private String route(String path) {
        if (path.equals("/internal/v1/runtime/embedding")) return path;
        if (path.equals("/internal/v1/source-processing-tasks")) return path;
        if (path.startsWith("/internal/v1/source-processing-tasks/")) return "/internal/v1/source-processing-tasks/{job}/{attempt}/result";
        if (path.startsWith("/internal/v1/pdf-tasks/")) return "/internal/v1/pdf-tasks/{job}/{attempt}";
        if (path.startsWith("/internal/v1/pdf-review-candidates/")) return "/internal/v1/pdf-review-candidates/{job}/{attempt}";
        if (path.equals("/internal/v1/capabilities")) return path;
        if (path.equals("/internal/v1/index-tasks")) return path;
        if (path.startsWith("/internal/v1/index-tasks/")) {
            if (path.endsWith("/result")) return "/internal/v1/index-tasks/{taskId}/result";
            return "/internal/v1/index-tasks/{taskId}";
        }
        if (path.equals("/internal/v1/index-cleanups")) return path;
        if (path.startsWith("/internal/v1/index-cleanups/")) return "/internal/v1/index-cleanups/{cleanupId}";
        return "unmatched";
    }
    private BusinessException unavailable(String code) { return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,code,"搜索处理服务暂不可用，原文仍可阅读"); }
}
