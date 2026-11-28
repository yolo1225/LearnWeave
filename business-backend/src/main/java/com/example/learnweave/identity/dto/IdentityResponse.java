package com.example.learnweave.identity.dto;

public record IdentityResponse(
        String userId,
        String username,
        String displayName,
        String role,
        String status,
        String learnerId
) {
}
