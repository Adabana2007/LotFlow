package com.lotflow.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.lotflow.entity.enums.DomainEnums.ReservationStatus;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * 秒杀库存 15 分钟预占与过期回收数据对象。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Getter
@Setter
@TableName("seckill_reservation")
public class SeckillReservationDO extends BaseDO {

    private Long orderId;
    private Long listingId;
    private Long channelId;
    private Long buyerId;
    private String reservationKey;
    private ReservationStatus status;
    private OffsetDateTime expiresAt;
}
