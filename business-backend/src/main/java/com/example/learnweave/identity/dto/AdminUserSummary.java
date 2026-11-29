package com.example.learnweave.identity.dto;

public record AdminUserSummary(
        String userId,
        String username,
        String displayName,
        String role,
        String status,
        String learnerId,
        long version
) {
}
