package com.lotflow.service;

import com.lotflow.vo.OrderVO;

/** 秒杀库存预占、订单创建和超时释放。 */
public interface SeckillService {

    OrderVO purchase(long buyerId, long listingId, String rawIdempotencyKey);

    void expireReservation(long reservationId);
}
