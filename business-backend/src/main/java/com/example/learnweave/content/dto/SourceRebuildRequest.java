package com.example.learnweave.content.dto;
import jakarta.validation.constraints.*;
import java.util.UUID;
public record SourceRebuildRequest(@NotNull UUID parsingRevisionId,@NotBlank String indexProfile,@NotNull Boolean rebuild) {}
