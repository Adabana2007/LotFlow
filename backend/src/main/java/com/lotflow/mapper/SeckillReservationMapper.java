package com.lotflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lotflow.entity.SeckillReservationDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 秒杀库存预占持久化接口。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Mapper
public interface SeckillReservationMapper extends BaseMapper<SeckillReservationDO> {

    /**
     * 按订单 ID 加锁读取秒杀预占记录，配合支付成单或超时释放同事务更新。
     *
     * @param orderId 订单 ID
     * @return 秒杀预占记录，非秒杀订单返回 {@code null}
     */
    @Select("""
            select id, order_id, listing_id, channel_id, buyer_id, reservation_key,
                   status, expires_at, create_time, update_time, is_deleted as deleted, version
            from seckill_reservation
            where order_id = #{orderId} and is_deleted = false
            for update
            """)
    SeckillReservationDO selectByOrderIdForUpdate(@Param("orderId") long orderId);

    /**
     * 只读查询订单对应的秒杀预占记录。
     *
     * @param orderId 订单 ID
     * @return 秒杀预占记录，不存在返回 {@code null}
     */
    @Select("""
            select id, order_id, listing_id, channel_id, buyer_id, reservation_key,
                   status, expires_at, create_time, update_time, is_deleted as deleted, version
            from seckill_reservation
            where order_id = #{orderId} and is_deleted = false
            """)
    SeckillReservationDO selectByOrderId(@Param("orderId") long orderId);

    /**
     * 批量读取订单关联的秒杀预占记录，用于列表聚合避免 N+1 查询。
     *
     * @param orderIds 订单 ID 列表
     * @return 秒杀预占记录列表
     */
    @Select("""
            <script>
            select id, order_id, listing_id, channel_id, buyer_id, reservation_key,
                   status, expires_at, create_time, update_time, is_deleted as deleted, version
            from seckill_reservation
            where is_deleted = false
              and order_id in
              <foreach collection="orderIds" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    List<SeckillReservationDO> selectByOrderIds(@Param("orderIds") List<Long> orderIds);
}
