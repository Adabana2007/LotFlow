package com.lotflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lotflow.entity.ListingReviewDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 商品审核历史记录持久化接口。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Mapper
public interface ListingReviewMapper extends BaseMapper<ListingReviewDO> {

    /**
     * 按商品与提审代数加锁读取审核记录，防止 AI 乱序回调或并发终审互相覆盖。
     *
     * @param listingId 商品 ID
     * @param generationNo 提审代数
     * @return 审核记录，不存在返回 {@code null}
     */
    @Select("""
            select id, listing_id, seller_id, generation_no, review_status, risk_level,
                   review_evidence, is_manual_required as manual_required, decision,
                   decision_source, reviewer_id, reviewed_at, rejection_reason,
                   create_time, update_time, is_deleted as deleted, version
            from listing_review
            where listing_id = #{listingId}
              and generation_no = #{generationNo}
              and is_deleted = false
            for update
            """)
    ListingReviewDO selectByListingAndGenerationForUpdate(@Param("listingId") long listingId,
                                                          @Param("generationNo") long generationNo);

    /**
     * 读取商品最近一次审核记录（加行锁），供人工终审或状态机更新使用。
     *
     * @param listingId 商品 ID
     * @return 最新审核记录，不存在返回 {@code null}
     */
    @Select("""
            select id, listing_id, seller_id, generation_no, review_status, risk_level,
                   review_evidence, is_manual_required as manual_required, decision,
                   decision_source, reviewer_id, reviewed_at, rejection_reason,
                   create_time, update_time, is_deleted as deleted, version
            from listing_review
            where listing_id = #{listingId} and is_deleted = false
            order by generation_no desc
            limit 1
            for update
            """)
    ListingReviewDO selectLatestForUpdate(@Param("listingId") long listingId);

    /**
     * 只读查询商品最新一次审核记录。
     *
     * @param listingId 商品 ID
     * @return 最新审核记录，不存在返回 {@code null}
     */
    @Select("""
            select id, listing_id, seller_id, generation_no, review_status, risk_level,
                   review_evidence, is_manual_required as manual_required, decision,
                   decision_source, reviewer_id, reviewed_at, rejection_reason,
                   create_time, update_time, is_deleted as deleted, version
            from listing_review
            where listing_id = #{listingId} and is_deleted = false
            order by generation_no desc
            limit 1
            """)
    ListingReviewDO selectLatestByListing(@Param("listingId") long listingId);

    /**
     * 查询商品当前最大提审代数，未提审过时返回 0。
     *
     * @param listingId 商品 ID
     * @return 当前最大代数
     */
    @Select("""
            select coalesce(max(generation_no), 0)
            from listing_review
            where listing_id = #{listingId} and is_deleted = false
            """)
    long selectMaxGeneration(@Param("listingId") long listingId);
}
