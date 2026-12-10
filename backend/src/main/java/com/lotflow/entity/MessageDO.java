package com.lotflow.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.lotflow.entity.enums.DomainEnums.RiskLevel;
import lombok.Getter;
import lombok.Setter;

/**
 * 私信聊天消息及 AI 站外导流风险初筛数据对象。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Getter
@Setter
@TableName("message")
public class MessageDO extends BaseDO {

    private Long conversationId;
    private Long senderId;
    private Long sequenceNo;
    private String content;
    private RiskLevel riskLevel;
    private String riskCategories;
    private String riskEvidence;

    /** 是否需要人工运营复核。 */
    @TableField("is_requires_human_review")
    private Boolean requiresHumanReview;
}
