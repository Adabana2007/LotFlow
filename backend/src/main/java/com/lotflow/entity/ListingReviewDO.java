package com.lotflow.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.lotflow.entity.enums.DomainEnums.ReviewDecisionSource;
import com.lotflow.entity.enums.DomainEnums.ReviewDecisionValue;
import com.lotflow.entity.enums.DomainEnums.ReviewStatus;
import com.lotflow.entity.enums.DomainEnums.RiskLevel;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * 商品审核历史记录数据对象（每次提审独立成行，保留完整 AI 证据与终审轨迹）。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Getter
@Setter
@TableName("listing_review")
public class ListingReviewDO extends BaseDO {

    private Long listingId;
    private Long sellerId;

    /** 同商品提审代数（从 1 递增，防 AI 乱序回调覆盖）。 */
    private Long generationNo;

    private ReviewStatus reviewStatus;
    private RiskLevel riskLevel;
    private String reviewEvidence;

    /** 是否受平台策略强制要求人工终审。 */
    @TableField("is_manual_required")
    private Boolean manualRequired;

    private ReviewDecisionValue decision;
    private ReviewDecisionSource decisionSource;
    private Long reviewerId;
    private OffsetDateTime reviewedAt;
    private String rejectionReason;
}
