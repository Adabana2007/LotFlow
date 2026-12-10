package com.lotflow.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lotflow.entity.enums.DomainEnums.AuctionStatus;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * 拍卖场次数据对象。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Getter
@Setter
@TableName("auction")
public class AuctionDO extends BaseDO {

    private Long listingId;
    private Long sellerId;
    private Integer attemptNo;
    private BigDecimal startPrice;
    private BigDecimal currentPrice;

    /** 本场有效出价次数冗余计数。 */
    private Integer bidCount;

    private AuctionStatus status;
    private OffsetDateTime startTime;
    private OffsetDateTime endTime;
    private Integer extensionSeconds;
    private Long highestBidderId;
    private Long highestBidId;
}
