package com.lotflow.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 运营后台 RAG 混合检索与 Rerank 调试请求参数。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
public record KnowledgeDebugSearchDTO(
        @NotBlank(message = "检索问题不能为空")
        @Size(max = 500, message = "检索问题长度不能超过 500 字")
        String query,

        @Min(value = 1, message = "topK 最小为 1")
        @Max(value = 15, message = "topK 最大为 15")
        Integer topK,

        @Size(max = 32, message = "文档类型长度不合法")
        String documentType
) {
}
