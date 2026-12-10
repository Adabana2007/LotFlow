package com.lotflow.vo;

import com.lotflow.entity.AiConversationDO;

import java.time.OffsetDateTime;

/**
 * AI Copilot 多轮对话会话列表项视图。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
public record AiConversationVO(
        String id,
        String threadId,
        String title,
        String lastIntent,
        int messageCount,
        OffsetDateTime lastMessageAt,
        OffsetDateTime createdAt
) {
    public static AiConversationVO from(AiConversationDO row) {
        return new AiConversationVO(
                row.getId().toString(),
                row.getThreadId(),
                row.getTitle(),
                row.getLastIntent(),
                row.getMessageCount() == null ? 0 : row.getMessageCount(),
                row.getLastMessageAt(),
                row.getCreateTime()
        );
    }
}
