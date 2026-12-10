package com.lotflow.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.lotflow.entity.enums.DomainEnums.OrderStatus;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * 交易订单主数据对象（售后争议拆表至 {@link OrderDisputeDO}，秒杀预占拆表至 {@link SeckillReservationDO}）。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Getter
@Setter
@TableName("trade_order")
public class OrderDO extends BaseDO {

    private String orderNo;
    private Long listingId;
    private Long auctionId;
    private Long sellerId;
    private Long buyerId;
    private String sourceType;

    /** 成交总金额（两位小数）。 */
    private BigDecimal amount;

    /** 抵扣的买家保证金金额（两位小数）。 */
    private BigDecimal depositApplied;

    private OrderStatus status;
    private OffsetDateTime paymentDeadline;
    private OffsetDateTime shipDeadline;
    private OffsetDateTime shippedAt;
    private OffsetDateTime receiptDeadline;
    private OffsetDateTime receivedAt;
    private OffsetDateTime disputeDeadline;

    /** 平台担保账户当前托管金额（两位小数）。 */
    private BigDecimal escrowAmount;

    /** 是否已消耗一次第二高顺延要约资格。 */
    @TableField("is_offered_second_chance")
    private Boolean offeredSecondChance;

    private String paymentKey;
    private OffsetDateTime paidAt;
    private String carrier;
    private String trackingNo;
}
