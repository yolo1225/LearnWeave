package com.example.learnweave.identity.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record AdminUserRoleRequest(
        @NotBlank @Size(max = 16) String role,
        @NotNull @PositiveOrZero Long expectedVersion,
        @NotBlank @Size(max = 72) String adminPassword
) {
}

