package com.lotflow.vo;

import com.lotflow.entity.AuctionDO;
import com.lotflow.entity.BidDO;

import java.time.OffsetDateTime;

/**
 * 拍卖出价结果视图。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
public record BidVO(
        String id,
        String auctionId,
        String bidderId,
        String amount,
        String depositRequired,
        OffsetDateTime createdAt,
        AuctionVO auction
) {
    public static BidVO from(BidDO bid, AuctionDO auction) {
        return new BidVO(bid.getId().toString(), bid.getAuctionId().toString(),
                bid.getBidderId().toString(), bid.getAmount().toPlainString(),
                bid.getDepositRequired().toPlainString(), bid.getCreateTime(),
                AuctionVO.from(auction));
    }
}
