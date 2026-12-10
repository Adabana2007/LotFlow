package com.lotflow.service;

import com.lotflow.common.CursorPageVO;
import com.lotflow.dto.PlaceBidDTO;
import com.lotflow.entity.ListingDO;
import com.lotflow.vo.AuctionVO;
import com.lotflow.vo.BidVO;
import com.lotflow.vo.ListingAuctionDetailVO;

/** 拍卖创建、出价、结束和取消流程。 */
public interface AuctionService {

    long createScheduledAuction(ListingDO listing);

    BidVO placeBid(long bidderId, long auctionId, PlaceBidDTO request, String rawIdempotencyKey);

    void processAuction(long auctionId);

    void cancel(long sellerId, long auctionId);

    AuctionVO get(long auctionId);

    /**
     * 按商品 ID 查询最新一场拍卖及最近 20 条脱敏出价记录，替代前端拉取全量列表过滤。
     *
     * @param listingId 商品 ID
     * @return 单件商品拍卖详情
     */
    ListingAuctionDetailVO getByListing(long listingId);

    CursorPageVO<AuctionVO> list(String cursor, int requestedLimit);

    CursorPageVO<BidVO> bids(long auctionId, String cursor, int requestedLimit);
}
