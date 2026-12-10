package com.lotflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lotflow.entity.ListingDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 商品主聚合持久化接口。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Mapper
public interface ListingMapper extends BaseMapper<ListingDO> {

    @Select("""
            select id, seller_id, title, description, category_code, condition_code, defects,
                   start_price, duration_hours, scheduled_start,
                   is_auto_downgrade as auto_downgrade, seckill_price, shop_price,
                   is_chat_enabled as chat_enabled, status, rejection_reason,
                   images_json, current_review_id, create_time, update_time,
                   is_deleted as deleted, version
            from listing
            where id = #{listingId} and is_deleted = false
            for update
            """)
    ListingDO selectByIdForUpdate(@Param("listingId") long listingId);

    @Select("""
            <script>
            select l.id, l.seller_id, l.title, l.description, l.defects, l.category_code, l.condition_code,
                   l.start_price, l.seckill_price, l.shop_price, l.status, l.scheduled_start, l.images_json,
                   u.display_name as seller_display_name, u.credit_score as seller_credit_score
            from listing l
            left join app_user u on u.id = l.seller_id
            where l.is_deleted = false
              and l.status in ('SCHEDULED', 'AUCTION_LIVE', 'SECKILL', 'SHOP')
              <if test="cursor != null">and l.id &lt; #{cursor}</if>
            order by l.id desc
            limit #{limit}
            </script>
            """)
    List<ListingDO> selectVisiblePage(@Param("cursor") Long cursor, @Param("limit") int limit);

    @Select("""
            <script>
            select l.id, l.seller_id, l.title, l.description, l.defects, l.category_code, l.condition_code,
                   l.start_price, l.seckill_price, l.shop_price, l.status, l.scheduled_start, l.images_json,
                   u.display_name as seller_display_name, u.credit_score as seller_credit_score
            from listing l
            left join app_user u on u.id = l.seller_id
            where l.is_deleted = false
              and l.status in ('SCHEDULED', 'AUCTION_LIVE', 'SECKILL', 'SHOP')
              and (l.title ilike concat('%', #{keyword}, '%')
                   or l.description ilike concat('%', #{keyword}, '%'))
              <if test="cursor != null">and l.id &lt; #{cursor}</if>
            order by l.id desc
            limit #{limit}
            </script>
            """)
    List<ListingDO> searchVisiblePage(@Param("keyword") String keyword,
                                      @Param("cursor") Long cursor,
                                      @Param("limit") int limit);

    @Select("""
            <script>
            select l.id, l.seller_id, l.title, l.description, l.defects, l.category_code, l.condition_code,
                   l.start_price, l.seckill_price, l.shop_price, l.status, l.scheduled_start, l.images_json,
                   u.display_name as seller_display_name, u.credit_score as seller_credit_score
            from listing l
            left join app_user u on u.id = l.seller_id
            where l.is_deleted = false
              and l.status in ('SCHEDULED', 'AUCTION_LIVE', 'SECKILL', 'SHOP')
              and l.id in
              <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    List<ListingDO> selectVisibleByIds(@Param("ids") List<Long> ids);

    /** 图片是商品 JSON 快照中的值对象，使用独立序列分配稳定图片 ID。 */
    @Select("select nextval('listing_image_id_seq')")
    long nextImageId();

    /** 后台待审核商品队列按 ID 倒序游标分页。 */
    @Select("""
            <script>
            select id, seller_id, title, description, category_code, condition_code, defects,
                   start_price, seckill_price, shop_price, status, current_review_id,
                   create_time, update_time
            from listing
            where is_deleted = false and status = 'PENDING_REVIEW'
              <if test="cursor != null">and id &lt; #{cursor}</if>
            order by id desc
            limit #{limit}
            </script>
            """)
    List<ListingDO> selectReviewPage(@Param("cursor") Long cursor, @Param("limit") int limit);
}
