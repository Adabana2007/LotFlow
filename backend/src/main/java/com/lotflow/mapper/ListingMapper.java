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
            select id, seller_id, title, description, defects, category_code, condition_code,
                   start_price, seckill_price, shop_price, status, scheduled_start, images_json
            from listing
            where is_deleted = false
              and status in ('SCHEDULED', 'AUCTION_LIVE', 'SECKILL', 'SHOP')
              <if test="cursor != null">and id &lt; #{cursor}</if>
            order by id desc
            limit #{limit}
            </script>
            """)
    List<ListingDO> selectVisiblePage(@Param("cursor") Long cursor, @Param("limit") int limit);

    @Select("""
            <script>
            select id, seller_id, title, description, defects, category_code, condition_code,
                   start_price, seckill_price, shop_price, status, scheduled_start, images_json
            from listing
            where is_deleted = false
              and status in ('SCHEDULED', 'AUCTION_LIVE', 'SECKILL', 'SHOP')
              and (title ilike concat('%', #{keyword}, '%')
                   or description ilike concat('%', #{keyword}, '%'))
              <if test="cursor != null">and id &lt; #{cursor}</if>
            order by id desc
            limit #{limit}
            </script>
            """)
    List<ListingDO> searchVisiblePage(@Param("keyword") String keyword,
                                      @Param("cursor") Long cursor,
                                      @Param("limit") int limit);

    @Select("""
            <script>
            select id, seller_id, title, description, defects, category_code, condition_code,
                   start_price, seckill_price, shop_price, status, scheduled_start, images_json
            from listing
            where is_deleted = false
              and status in ('SCHEDULED', 'AUCTION_LIVE', 'SECKILL', 'SHOP')
              and id in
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
