package com.example.learnweave.identity.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AdminSessionsRevokeRequest(
        @NotBlank @Size(max = 72) String adminPassword
) {
}
