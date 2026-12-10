package com.lotflow.vo;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 单件商品关联拍卖详情及最近出价记录视图（替代前端拉取全量 100 条拍卖列表过滤）。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
public record ListingAuctionDetailVO(
        AuctionVO auction,
        String minimumNextBid,
        List<PublicBidVO> recentBids
) {
    /**
     * 脱敏出价记录条目（保护竞买人隐私的同时支持实时跳价时间线展示）。
     */
    public record PublicBidVO(
            String id,
            String bidderId,
            String bidderMask,
            String amount,
            OffsetDateTime createdAt
    ) {
    }
}
