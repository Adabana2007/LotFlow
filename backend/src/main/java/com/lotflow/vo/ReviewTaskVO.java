package com.lotflow.vo;

import com.lotflow.entity.ListingDO;
import com.lotflow.entity.ListingReviewDO;

import java.time.OffsetDateTime;

/**
 * 商品审核任务运营视图（聚合商品主表与最新审核历史记录）。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
public record ReviewTaskVO(
        String id,
        String listingId,
        String sellerId,
        String status,
        String riskLevel,
        String evidenceSummary,
        boolean manualRequired,
        OffsetDateTime createdAt
) {
    public static ReviewTaskVO from(ListingDO listing, ListingReviewDO review) {
        String reviewStatus = review != null && review.getReviewStatus() != null
                ? review.getReviewStatus().name()
                : listing.getStatus().name();
        String riskLevel = review != null && review.getRiskLevel() != null
                ? review.getRiskLevel().name()
                : null;
        String evidence = review == null ? null : review.getReviewEvidence();
        boolean manual = review == null || Boolean.TRUE.equals(review.getManualRequired());
        OffsetDateTime created = review != null && review.getCreateTime() != null
                ? review.getCreateTime()
                : listing.getCreateTime();
        return new ReviewTaskVO(listing.getId().toString(), listing.getId().toString(),
                listing.getSellerId().toString(), reviewStatus, riskLevel, evidence, manual, created);
    }
}
