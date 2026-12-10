package com.lotflow.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * AI Copilot 多轮对话会话头数据对象（与 LangGraph thread_id 一一对应）。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Getter
@Setter
@TableName("ai_conversation")
public class AiConversationDO extends BaseDO {

    private String threadId;
    private Long userId;
    private String title;
    private String lastIntent;
    private Integer messageCount;
    private OffsetDateTime lastMessageAt;
}
