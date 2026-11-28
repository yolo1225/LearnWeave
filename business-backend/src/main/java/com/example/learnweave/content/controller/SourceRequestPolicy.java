package com.example.learnweave.content.controller;

import com.example.learnweave.common.BusinessException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;

import java.util.Set;

/** 资料接口的协议检查，不承担身份认证或业务事务。 */
public final class SourceRequestPolicy {
    private SourceRequestPolicy() {}

    public static void requireEmptyObject(JsonNode body) {
        // 不使用空 DTO 的宽松反序列化：数组、null、标量和任意字段均须拒绝。
        if (body == null || !body.isObject() || body.size() != 0) {
            throw invalidRequest();
        }
    }

    public static void requireQueryParameters(HttpServletRequest request, String... allowed) {
        Set<String> names = Set.of(allowed);
        request.getParameterMap().forEach((name, values) -> {
            if (!names.contains(name) || values.length != 1) {
                throw invalidRequest();
            }
        });
    }

    public static BusinessException invalidRequest() {
        return new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "请求参数不符合接口约定");
    }
}
