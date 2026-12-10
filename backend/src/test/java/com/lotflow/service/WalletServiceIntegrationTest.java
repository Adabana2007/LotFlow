package com.lotflow.service;

import com.lotflow.IntegrationTestSupport;
import com.lotflow.common.BusinessException;
import com.lotflow.entity.WalletAccountDO;
import com.lotflow.entity.WalletTransactionDO;
import com.lotflow.mapper.WalletAccountMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 钱包资金守恒、幂等入账、余额不足防超扣及双向并发转账防死锁集成测试。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
class WalletServiceIntegrationTest extends IntegrationTestSupport {

    @Autowired
    private WalletAccountMapper walletAccountMapper;

    @Test
    @DisplayName("充值 → 冻结 → 托管 → 结算全链路资金总额守恒且幂等键防重复扣款")
    void escrowLifecycleConservesFundsAndIsIdempotent() {
        long buyerId = createUserWithWallet("资金买家", new BigDecimal("1000.00"));
        long sellerId = createUserWithWallet("资金卖家", new BigDecimal("100.00"));
        BigDecimal escrowBefore = walletAccountMapper.selectByCode(WalletService.ESCROW_ACCOUNT).getAvailableBalance();

        String freezeKey = "wallet:test:freeze:" + UUID.randomUUID();
        walletService.freeze(buyerId, new BigDecimal("100.00"), freezeKey);
        // 相同幂等业务键重复冻结必须直接跳过
        walletService.freeze(buyerId, new BigDecimal("100.00"), freezeKey);

        WalletAccountDO buyerAfterFreeze = walletService.getWallet(buyerId);
        assertThat(buyerAfterFreeze.getAvailableBalance()).isEqualByComparingTo("900.00");
        assertThat(buyerAfterFreeze.getFrozenBalance()).isEqualByComparingTo("100.00");

        // 保证金转托管 + 尾款转托管
        walletService.moveFrozenToEscrow(buyerId, new BigDecimal("100.00"), "wallet:test:mfe:" + UUID.randomUUID());
        walletService.moveAvailableToEscrow(buyerId, new BigDecimal("400.00"), "wallet:test:mae:" + UUID.randomUUID());

        BigDecimal escrowDuring = walletAccountMapper.selectByCode(WalletService.ESCROW_ACCOUNT).getAvailableBalance();
        assertThat(escrowDuring.subtract(escrowBefore)).isEqualByComparingTo("500.00");

        // 担保账户放款给卖家
        walletService.transferEscrowToAvailable(sellerId, new BigDecimal("500.00"), "wallet:test:settle:" + UUID.randomUUID());

        WalletAccountDO buyerEnd = walletService.getWallet(buyerId);
        WalletAccountDO sellerEnd = walletService.getWallet(sellerId);
        BigDecimal escrowEnd = walletAccountMapper.selectByCode(WalletService.ESCROW_ACCOUNT).getAvailableBalance();

        assertThat(buyerEnd.getAvailableBalance()).isEqualByComparingTo("500.00");
        assertThat(buyerEnd.getFrozenBalance()).isEqualByComparingTo("0.00");
        assertThat(sellerEnd.getAvailableBalance()).isEqualByComparingTo("600.00");
        assertThat(escrowEnd).isEqualByComparingTo(escrowBefore);

        // 余额不足时 SQL 条件更新拒绝透支
        assertThatThrownBy(() -> walletService.freeze(buyerId, new BigDecimal("999.00"), "wallet:overdraw:" + UUID.randomUUID()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("可用余额不足");

        List<WalletTransactionDO> ledger = walletService.transactions(buyerId, null, 20);
        assertThat(ledger).isNotEmpty();
        assertThat(ledger.get(0).getAvailableAfter()).isEqualByComparingTo("500.00");
    }

    @Test
    @DisplayName("A→B 与 B→A 并发互转按 account_code 字典序加锁，无死锁且总额守恒")
    void bidirectionalConcurrentTransfersNeverDeadlock() throws Exception {
        long userA = createUserWithWallet("互转用户A", new BigDecimal("2000.00"));
        long userB = createUserWithWallet("互转用户B", new BigDecimal("2000.00"));

        walletService.freeze(userA, new BigDecimal("500.00"), "bi:freeze:a:" + UUID.randomUUID());
        walletService.freeze(userB, new BigDecimal("500.00"), "bi:freeze:b:" + UUID.randomUUID());

        ThreadPoolExecutor executor = newBoundedExecutor(4, "wallet-bi");
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<?> f1 = executor.submit(() -> {
                awaitUnchecked(start);
                for (int i = 0; i < 5; i++) {
                    walletService.transferFrozenToUser(userA, userB, new BigDecimal("50.00"),
                            "bi:a2b:" + i + ":" + UUID.randomUUID());
                }
            });
            Future<?> f2 = executor.submit(() -> {
                awaitUnchecked(start);
                for (int i = 0; i < 5; i++) {
                    walletService.transferFrozenToUser(userB, userA, new BigDecimal("50.00"),
                            "bi:b2a:" + i + ":" + UUID.randomUUID());
                }
            });
            start.countDown();
            f1.get();
            f2.get();
        } finally {
            executor.shutdownNow();
        }

        WalletAccountDO a = walletService.getWallet(userA);
        WalletAccountDO b = walletService.getWallet(userB);
        BigDecimal total = a.getAvailableBalance().add(a.getFrozenBalance())
                .add(b.getAvailableBalance()).add(b.getFrozenBalance());
        assertThat(total).isEqualByComparingTo("4000.00");
        assertThat(a.getFrozenBalance()).isEqualByComparingTo("250.00");
        assertThat(b.getFrozenBalance()).isEqualByComparingTo("250.00");
    }

    private void awaitUnchecked(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
