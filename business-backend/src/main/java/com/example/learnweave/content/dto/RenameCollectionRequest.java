package com.example.learnweave.content.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** 改名只接受名称和客户端已读取的版本，不接受 owner 或状态。 */
@JsonIgnoreProperties(ignoreUnknown = false)
public record RenameCollectionRequest(
        @NotBlank(message = "集合名称不能为空")
        @Size(max = 200, message = "集合名称编码长度过长")
        String name,
        @NotNull(message = "集合版本不能为空")
        @Positive(message = "集合版本必须为正整数")
        Long expectedVersion
) {}