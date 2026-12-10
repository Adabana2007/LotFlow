package com.lotflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lotflow.entity.OrderDisputeDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 订单售后争议持久化接口。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Mapper
public interface OrderDisputeMapper extends BaseMapper<OrderDisputeDO> {

    /**
     * 按订单 ID 加锁查询最新一条争议记录，保障裁决与资金放款原子一致。
     *
     * @param orderId 订单 ID
     * @return 最新争议记录，不存在返回 {@code null}
     */
    @Select("""
            select id, order_id, listing_id, buyer_id, seller_id, status, reason, evidence,
                   resolution, resolved_by, opened_at, resolved_at,
                   create_time, update_time, is_deleted as deleted, version
            from order_dispute
            where order_id = #{orderId} and is_deleted = false
            order by id desc
            limit 1
            for update
            """)
    OrderDisputeDO selectLatestByOrderForUpdate(@Param("orderId") long orderId);

    /**
     * 只读查询订单最新一条争议记录。
     *
     * @param orderId 订单 ID
     * @return 最新争议记录，不存在返回 {@code null}
     */
    @Select("""
            select id, order_id, listing_id, buyer_id, seller_id, status, reason, evidence,
                   resolution, resolved_by, opened_at, resolved_at,
                   create_time, update_time, is_deleted as deleted, version
            from order_dispute
            where order_id = #{orderId} and is_deleted = false
            order by id desc
            limit 1
            """)
    OrderDisputeDO selectLatestByOrder(@Param("orderId") long orderId);

    /**
     * 批量查询多个订单的最新争议记录，用于列表聚合避免 N+1 查询。
     *
     * @param orderIds 订单 ID 列表
     * @return 争议记录列表
     */
    @Select("""
            <script>
            select distinct on (order_id)
                   id, order_id, listing_id, buyer_id, seller_id, status, reason, evidence,
                   resolution, resolved_by, opened_at, resolved_at,
                   create_time, update_time, is_deleted as deleted, version
            from order_dispute
            where is_deleted = false
              and order_id in
              <foreach collection="orderIds" item="id" open="(" separator="," close=")">#{id}</foreach>
            order by order_id, id desc
            </script>
            """)
    List<OrderDisputeDO> selectLatestByOrderIds(@Param("orderIds") List<Long> orderIds);
}
