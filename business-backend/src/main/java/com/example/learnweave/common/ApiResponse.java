package com.example.learnweave.common;

public record ApiResponse<T>(
        String requestId,
        T data,
        ApiError error
) {
    public static <T> ApiResponse<T> success(String requestId, T data) {
        return new ApiResponse<>(requestId, data, null);
    }

    public static ApiResponse<Void> failure(String requestId, ApiError error) {
        return new ApiResponse<>(requestId, null, error);
    }
}
