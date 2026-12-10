package com.lotflow.task;

import com.lotflow.entity.OrderDO;
import com.lotflow.mapper.AuctionMapper;
import com.lotflow.mapper.OrderMapper;
import com.lotflow.mapper.SaleChannelMapper;
import com.lotflow.service.AuctionService;
import com.lotflow.service.ChannelService;
import com.lotflow.service.OrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 交易超时状态与渠道流转的分布式定时补偿任务（通过 ShedLock Redis 互斥锁保证集群单实例执行）。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CommerceTask {

    private final AuctionMapper auctionMapper;
    private final SaleChannelMapper channelMapper;
    private final OrderMapper orderMapper;
    private final AuctionService auctionService;
    private final ChannelService channelService;
    private final OrderService orderService;

    /**
     * 定时扫描到期拍卖、降级渠道、超时流拍决策和履约超时订单。
     */
    @Scheduled(fixedDelayString = "${lotflow.tasks.commerce-delay:3000}")
    @SchedulerLock(name = "commerceCompensation", lockAtLeastFor = "PT2S", lockAtMostFor = "PT2M")
    public void runCommerceCompensation() {
        // 各业务域独立失败，单条超时链路异常不能阻止其他库存和资金事实收敛。
        runSafely("auction", () -> auctionMapper.selectDue()
                .forEach(row -> auctionService.processAuction(row.getId())));
        runSafely("channel", () -> channelMapper.selectDue()
                .forEach(row -> channelService.processDueChannel(row.getId())));
        runSafely("decision", () -> channelMapper.selectExpiredDecisions()
                .forEach(row -> channelService.expireDecision(row.getId())));
        runSafely("order", () -> orderMapper.selectDue().forEach(this::processOrder));
    }

    private void processOrder(OrderDO row) {
        switch (row.getStatus()) {
            case PENDING_PAYMENT, SECOND_CHANCE -> orderService.processPendingPayment(row.getId());
            case PAID -> orderService.processSellerShipTimeout(row.getId());
            case SHIPPED -> orderService.autoConfirmReceipt(row.getId());
            case RECEIVED -> orderService.completeAfterDisputeWindow(row.getId());
            default -> {
                // 其他状态没有到期待办；查询条件已排除它们，这里保持显式收敛。
            }
        }
    }

    private void runSafely(String task, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException exception) {
            // 下轮扫描继续补偿；日志保留异常对象和任务名，便于区分具体状态机故障。
            log.warn("compensation task failed, task={}", task, exception);
        }
    }
}
