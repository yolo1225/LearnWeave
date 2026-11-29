package com.example.learnweave.identity.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AdminPasswordResetRequest(
        @NotBlank @Size(min = 8, max = 72) String password,
        @NotBlank @Size(max = 72) String adminPassword
) {
}
