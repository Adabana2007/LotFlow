package com.lotflow.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * AI Copilot SSE 流式提问请求参数。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
public record AssistantStreamRequestDTO(
        @NotBlank(message = "问题不能为空")
        @Size(max = 2000, message = "问题长度不能超过 2000 字")
        String question,

        @Size(max = 64, message = "会话线程 ID 不合法")
        String threadId
) {
}
