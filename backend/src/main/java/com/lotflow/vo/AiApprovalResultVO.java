package com.lotflow.vo;

import java.time.OffsetDateTime;

/**
 * AI Copilot HITL 审批确认与业务事务真实执行结果视图。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
public record AiApprovalResultVO(
        String approvalId,
        String threadId,
        String actionType,
        String status,
        String listingId,
        String summary,
        OffsetDateTime executedAt
) {
}
