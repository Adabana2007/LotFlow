package com.lotflow.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lotflow.entity.enums.DomainEnums.DisputeStatus;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * 订单售后争议与平台裁决数据对象。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Getter
@Setter
@TableName("order_dispute")
public class OrderDisputeDO extends BaseDO {

    private Long orderId;
    private Long listingId;
    private Long buyerId;
    private Long sellerId;
    private DisputeStatus status;
    private String reason;
    private String evidence;
    private String resolution;
    private Long resolvedBy;
    private OffsetDateTime openedAt;
    private OffsetDateTime resolvedAt;
}
