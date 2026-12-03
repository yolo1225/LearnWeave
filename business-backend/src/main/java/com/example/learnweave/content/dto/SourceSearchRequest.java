package com.example.learnweave.content.dto;
import jakarta.validation.constraints.*;
public record SourceSearchRequest(@NotBlank @Size(max=2000) String query,
                                  @Min(1) @Max(20) Integer topK) {}
