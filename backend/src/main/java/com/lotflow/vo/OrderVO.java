package com.lotflow.vo;

import com.lotflow.entity.OrderDO;
import com.lotflow.entity.OrderDisputeDO;
import com.lotflow.entity.SeckillReservationDO;

import java.time.OffsetDateTime;

/**
 * 交易订单详情视图（聚合主订单、独立争议表与秒杀预占表）。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
public record OrderVO(
        String id,
        String orderNo,
        String listingId,
        String buyerId,
        String sellerId,
        String sourceType,
        String amount,
        String depositApplied,
        String status,
        OffsetDateTime paymentDeadline,
        OffsetDateTime shipDeadline,
        OffsetDateTime shippedAt,
        OffsetDateTime receiptDeadline,
        OffsetDateTime receivedAt,
        OffsetDateTime disputeDeadline,
        OffsetDateTime disputeOpenedAt,
        Boolean offeredSecondChance,
        String escrowAmount,
        OffsetDateTime paidAt,
        String carrier,
        String trackingNo,
        String disputeStatus,
        String disputeReason,
        String disputeEvidence,
        String disputeResolution,
        OffsetDateTime disputeResolvedAt,
        String reservationStatus,
        OffsetDateTime reservationExpiresAt
) {
    public static OrderVO from(OrderDO order) {
        return from(order, null, null);
    }

    public static OrderVO from(OrderDO order, OrderDisputeDO dispute,
                               SeckillReservationDO reservation) {
        return new OrderVO(
                order.getId().toString(),
                order.getOrderNo(),
                order.getListingId().toString(),
                order.getBuyerId().toString(),
                order.getSellerId().toString(),
                order.getSourceType(),
                order.getAmount().toPlainString(),
                order.getDepositApplied().toPlainString(),
                order.getStatus().name(),
                order.getPaymentDeadline(),
                order.getShipDeadline(),
                order.getShippedAt(),
                order.getReceiptDeadline(),
                order.getReceivedAt(),
                order.getDisputeDeadline(),
                dispute == null ? null : dispute.getOpenedAt(),
                order.getOfferedSecondChance(),
                order.getEscrowAmount() == null ? null : order.getEscrowAmount().toPlainString(),
                order.getPaidAt(),
                order.getCarrier(),
                order.getTrackingNo(),
                dispute == null || dispute.getStatus() == null ? null : dispute.getStatus().name(),
                dispute == null ? null : dispute.getReason(),
                dispute == null ? null : dispute.getEvidence(),
                dispute == null ? null : dispute.getResolution(),
                dispute == null ? null : dispute.getResolvedAt(),
                reservation == null || reservation.getStatus() == null
                        ? null : reservation.getStatus().name(),
                reservation == null ? null : reservation.getExpiresAt());
    }
}
