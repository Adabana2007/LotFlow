package com.lotflow.service;

import com.lotflow.IntegrationTestSupport;
import com.lotflow.common.BusinessException;
import com.lotflow.common.Money;
import com.lotflow.dto.PlaceBidDTO;
import com.lotflow.entity.AuctionDO;
import com.lotflow.entity.ListingDO;
import com.lotflow.entity.WalletAccountDO;
import com.lotflow.entity.enums.DomainEnums.AuctionStatus;
import com.lotflow.entity.enums.DomainEnums.ListingStatus;
import com.lotflow.mapper.AuctionMapper;
import com.lotflow.vo.BidVO;
import com.lotflow.vo.ListingAuctionDetailVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 拍卖出价并发锁、防狙击延拍、保证金解冻切换与幂等重试集成测试。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
class AuctionServiceIntegrationTest extends IntegrationTestSupport {

    @Autowired
    private AuctionService auctionService;

    @Autowired
    private AuctionMapper auctionMapper;

    @Test
    @DisplayName("相同价格并发出价仅 1 人成功且保证金与 bid_count 严格一致")
    void concurrentSamePriceBidsOnlyOneWins() throws Exception {
        long sellerId = createUserWithWallet("卖家A", new BigDecimal("5000.00"));
        ListingDO listing = insertListing(sellerId, ListingStatus.AUCTION_LIVE,
                new BigDecimal("1000.00"), new BigDecimal("900.00"), new BigDecimal("800.00"));
        OffsetDateTime now = databaseTimeMapper.now();
        AuctionDO auction = insertLiveAuction(listing.getId(), sellerId, new BigDecimal("1000.00"),
                now.minusMinutes(10), now.plusHours(2));

        int bidderCount = 8;
        List<Long> bidders = new ArrayList<>();
        for (int i = 0; i < bidderCount; i++) {
            bidders.add(createUserWithWallet("并发买家" + i, new BigDecimal("5000.00")));
        }

        ThreadPoolExecutor executor = newBoundedExecutor(bidderCount, "bid-race");
        CountDownLatch ready = new CountDownLatch(bidderCount);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger conflictCount = new AtomicInteger();
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (Long bidderId : bidders) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    try {
                        start.await();
                        auctionService.placeBid(bidderId, auction.getId(),
                                new PlaceBidDTO("1050.00"), "race-bid-" + bidderId + "-" + UUID.randomUUID());
                        successCount.incrementAndGet();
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

        assertThat(successCount.get()).isEqualTo(1);
        assertThat(conflictCount.get()).isEqualTo(bidderCount - 1);

        AuctionDO updated = auctionMapper.selectById(auction.getId());
        assertThat(updated.getCurrentPrice()).isEqualByComparingTo("1050.00");
        assertThat(updated.getBidCount()).isEqualTo(1);
        assertThat(updated.getHighestBidderId()).isNotNull();

        BigDecimal expectedDeposit = Money.buyerDeposit(new BigDecimal("1050.00"));
        WalletAccountDO winnerWallet = walletService.getWallet(updated.getHighestBidderId());
        assertThat(winnerWallet.getFrozenBalance()).isEqualByComparingTo(expectedDeposit);

        ListingAuctionDetailVO detail = auctionService.getByListing(listing.getId());
        assertThat(detail.recentBids()).hasSize(1);
        assertThat(detail.auction().bidCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("结拍前 2 分钟内出价触发防狙击延拍，且重复幂等键不重复冻结保证金")
    void antiSnipingExtensionAndIdempotentRetry() {
        long sellerId = createUserWithWallet("卖家B", new BigDecimal("2000.00"));
        long buyerId = createUserWithWallet("防狙击买家", new BigDecimal("5000.00"));
        ListingDO listing = insertListing(sellerId, ListingStatus.AUCTION_LIVE,
                new BigDecimal("500.00"), new BigDecimal("450.00"), new BigDecimal("400.00"));

        OffsetDateTime now = databaseTimeMapper.now();
        OffsetDateTime originalEnd = now.plusSeconds(90);
        AuctionDO auction = insertLiveAuction(listing.getId(), sellerId, new BigDecimal("500.00"),
                now.minusHours(1), originalEnd);

        String idempotencyKey = "idem-bid-" + UUID.randomUUID();
        BidVO first = auctionService.placeBid(buyerId, auction.getId(), new PlaceBidDTO("510.00"), idempotencyKey);
        BidVO replay = auctionService.placeBid(buyerId, auction.getId(), new PlaceBidDTO("510.00"), idempotencyKey);

        assertThat(replay.id()).isEqualTo(first.id());
        assertThat(replay.amount()).isEqualTo("510.00");

        AuctionDO reloaded = auctionMapper.selectById(auction.getId());
        assertThat(reloaded.getBidCount()).isEqualTo(1);
        assertThat(reloaded.getExtensionSeconds()).isGreaterThan(0);
        assertThat(reloaded.getEndTime()).isAfter(originalEnd);

        WalletAccountDO wallet = walletService.getWallet(buyerId);
        assertThat(wallet.getFrozenBalance()).isEqualByComparingTo(Money.buyerDeposit(new BigDecimal("510.00")));
    }

    @Test
    @DisplayName("当前最高出价者不能连续自己加价，需等其他买家超越后才可再次出价")
    void highestBidderCannotSelfOutbid() {
        long sellerId = createUserWithWallet("卖家C", new BigDecimal("2000.00"));
        long buyerA = createUserWithWallet("买家A", new BigDecimal("5000.00"));
        long buyerB = createUserWithWallet("买家B", new BigDecimal("5000.00"));
        ListingDO listing = insertListing(sellerId, ListingStatus.AUCTION_LIVE,
                new BigDecimal("1000.00"), new BigDecimal("900.00"), new BigDecimal("800.00"));
        OffsetDateTime now = databaseTimeMapper.now();
        AuctionDO auction = insertLiveAuction(listing.getId(), sellerId, new BigDecimal("1000.00"),
                now.minusMinutes(10), now.plusHours(2));

        auctionService.placeBid(buyerA, auction.getId(), new PlaceBidDTO("1050.00"),
                "self-bid-1-" + UUID.randomUUID());

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                auctionService.placeBid(buyerA, auction.getId(), new PlaceBidDTO("1100.00"),
                        "self-bid-2-" + UUID.randomUUID()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("最高出价者");

        auctionService.placeBid(buyerB, auction.getId(), new PlaceBidDTO("1100.00"),
                "other-bid-" + UUID.randomUUID());
        BidVO secondBidFromA = auctionService.placeBid(buyerA, auction.getId(), new PlaceBidDTO("1150.00"),
                "self-bid-3-" + UUID.randomUUID());
        assertThat(secondBidFromA.amount()).isEqualTo("1150.00");
    }

    private AuctionDO insertLiveAuction(long listingId, long sellerId, BigDecimal startPrice,
                                        OffsetDateTime startTime, OffsetDateTime endTime) {
        AuctionDO auction = new AuctionDO();
        auction.setListingId(listingId);
        auction.setSellerId(sellerId);
        auction.setAttemptNo(1);
        auction.setStartPrice(startPrice);
        auction.setCurrentPrice(startPrice);
        auction.setBidCount(0);
        auction.setStatus(AuctionStatus.LIVE);
        auction.setStartTime(startTime);
        auction.setEndTime(endTime);
        auction.setExtensionSeconds(0);
        auctionMapper.insert(auction);
        return auction;
    }
}
