package com.lotflow.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * AI Copilot HITL 写操作审批确认请求参数。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
public record AssistantApprovalDTO(
        @NotNull(message = "approved 不能为空")
        Boolean approved,

        @Size(max = 500, message = "审批备注不能超过 500 字")
        String reason
) {
}
