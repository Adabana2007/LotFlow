package com.lotflow.vo;

import com.lotflow.entity.AuctionDO;

import java.time.OffsetDateTime;

/**
 * 拍卖场次当前状态视图。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
public record AuctionVO(
        String id,
        String listingId,
        String sellerId,
        String startPrice,
        String currentPrice,
        int bidCount,
        String status,
        OffsetDateTime startTime,
        OffsetDateTime endTime,
        int extensionSeconds,
        String highestBidderId
) {
    public static AuctionVO from(AuctionDO auction) {
        return new AuctionVO(auction.getId().toString(), auction.getListingId().toString(),
                auction.getSellerId().toString(), auction.getStartPrice().toPlainString(),
                auction.getCurrentPrice().toPlainString(),
                auction.getBidCount() == null ? 0 : auction.getBidCount(),
                auction.getStatus().name(), auction.getStartTime(), auction.getEndTime(),
                auction.getExtensionSeconds(),
                auction.getHighestBidderId() == null ? null : auction.getHighestBidderId().toString());
    }
}
