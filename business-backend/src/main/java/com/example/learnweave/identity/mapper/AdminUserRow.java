package com.example.learnweave.identity.mapper;

public record AdminUserRow(
        String userId,
        String username,
        String displayName,
        String role,
        String status,
        String learnerId,
        long version
) {
}
