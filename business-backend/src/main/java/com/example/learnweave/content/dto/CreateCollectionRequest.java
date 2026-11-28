package com.example.learnweave.content.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
/** 创建接口仅接受 name，拒绝客户端注入 owner、role 等未知属性。 */
@JsonIgnoreProperties(ignoreUnknown = false)
public record CreateCollectionRequest(
    @NotBlank(message = "集合名称不能为空")
    @Size(max = 200,message = "集合名称不能过长")
    String name
){}
