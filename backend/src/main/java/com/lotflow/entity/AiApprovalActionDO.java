package com.lotflow.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.lotflow.common.JsonbStringTypeHandler;
import com.lotflow.entity.enums.DomainEnums.AiApprovalActionType;
import com.lotflow.entity.enums.DomainEnums.AiApprovalStatus;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * AI Copilot HITL 写操作审批提案与事务级幂等执行数据对象。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Getter
@Setter
@TableName(value = "ai_approval_action", autoResultMap = true)
public class AiApprovalActionDO extends BaseDO {

    private String threadId;
    private Long conversationId;
    private Long userId;
    private Long listingId;
    private AiApprovalActionType actionType;

    /** 待执行写操作参数快照 JSON。 */
    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String payloadJson;

    private AiApprovalStatus status;
    private String rejectReason;
    private OffsetDateTime executedAt;
    private String idempotencyKey;
}
