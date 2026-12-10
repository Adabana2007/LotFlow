package com.lotflow.service;

import com.lotflow.IntegrationTestSupport;
import com.lotflow.common.BusinessException;
import com.lotflow.entity.ListingDO;
import com.lotflow.entity.SaleChannelDO;
import com.lotflow.entity.SeckillReservationDO;
import com.lotflow.entity.enums.DomainEnums.ListingStatus;
import com.lotflow.entity.enums.DomainEnums.ReservationStatus;
import com.lotflow.entity.enums.DomainEnums.SaleChannelStatus;
import com.lotflow.entity.enums.DomainEnums.SaleChannelType;
import com.lotflow.mapper.SaleChannelMapper;
import com.lotflow.mapper.SeckillReservationMapper;
import com.lotflow.vo.OrderVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 单库存 24h 秒杀 20 线程高并发防超卖（Redis Lua + PostgreSQL 行锁 + 独立预占表）集成测试。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
class SeckillServiceIntegrationTest extends IntegrationTestSupport {

    @Autowired
    private SeckillService seckillService;

    @Autowired
    private SaleChannelMapper saleChannelMapper;

    @Autowired
    private SeckillReservationMapper seckillReservationMapper;

    @Test
    @DisplayName("20 线程高并发抢购同一单库存秒杀商品：严格 1 人成单、19 人冲突、0 超卖")
    void highConcurrencySeckillZeroOversell() throws Exception {
        long sellerId = createUserWithWallet("秒杀卖家", new BigDecimal("1000.00"));
        ListingDO listing = insertListing(sellerId, ListingStatus.SECKILL,
                new BigDecimal("800.00"), new BigDecimal("699.00"), new BigDecimal("599.00"));

        OffsetDateTime now = databaseTimeMapper.now();
        SaleChannelDO channel = new SaleChannelDO();
        channel.setListingId(listing.getId());
        channel.setChannel(SaleChannelType.SECKILL);
        channel.setStatus(SaleChannelStatus.ACTIVE);
        channel.setPrice(new BigDecimal("699.00"));
        channel.setStartsAt(now.minusMinutes(5));
        channel.setEndsAt(now.plusHours(24));
        saleChannelMapper.insert(channel);

        int concurrency = 20;
        List<Long> buyers = new ArrayList<>();
        for (int i = 0; i < concurrency; i++) {
            buyers.add(createUserWithWallet("秒杀买家" + i, new BigDecimal("2000.00")));
        }

        ThreadPoolExecutor executor = newBoundedExecutor(concurrency, "seckill-stress");
        CountDownLatch ready = new CountDownLatch(concurrency);
        CountDownLatch start = new CountDownLatch(1);
        List<OrderVO> createdOrders = new CopyOnWriteArrayList<>();
        AtomicInteger conflictCount = new AtomicInteger();

        try {
            List<Future<?>> futures = new ArrayList<>();
            for (Long buyerId : buyers) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    try {
                        start.await();
                        OrderVO order = seckillService.purchase(buyerId, listing.getId(),
                                "sk-" + buyerId + "-" + UUID.randomUUID());
                        createdOrders.add(order);
                    } catch (BusinessException expected) {
                        conflictCount.incrementAndGet();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                }));
            }
            ready.await();
            start.countDown();
            for (Future<?> future : futures) {
                future.get();
            }
        } finally {
            executor.shutdownNow();
        }

        assertThat(createdOrders).hasSize(1);
        assertThat(conflictCount.get()).isEqualTo(concurrency - 1);

        OrderVO winnerOrder = createdOrders.get(0);
        assertThat(winnerOrder.amount()).isEqualTo("699.00");

        SaleChannelDO updatedChannel = saleChannelMapper.selectById(channel.getId());
        assertThat(updatedChannel.getStatus()).isEqualTo(SaleChannelStatus.SOLD);
        assertThat(updatedChannel.getOrderId()).isEqualTo(Long.parseLong(winnerOrder.id()));

        SeckillReservationDO reservation = seckillReservationMapper.selectByOrderId(Long.parseLong(winnerOrder.id()));
        assertThat(reservation).isNotNull();
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.RESERVED);
    }
}
