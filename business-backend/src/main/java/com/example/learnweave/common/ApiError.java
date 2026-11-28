package com.example.learnweave.common;

import java.util.Map;

public record ApiError(
        String code,
        String message,
        Map<String, String> details
) {
}
