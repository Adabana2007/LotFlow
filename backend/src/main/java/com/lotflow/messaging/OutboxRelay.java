package com.lotflow.messaging;

import com.lotflow.config.RabbitConfig;
import com.lotflow.entity.OutboxEventDO;
import com.lotflow.mapper.OutboxEventMapper;
import com.lotflow.service.OperationMetricsService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 事务发件箱（Transactional Outbox）中继器：
 * <ul>
 *   <li>每次按小批量 + {@code FOR UPDATE SKIP LOCKED} 逐条投递并立即提交，避免长事务占用连接池；</li>
 *   <li>结合 RabbitMQ Publisher Confirm 与 Mandatory Return 双重校验保证投递可靠性；</li>
 *   <li>失败事件采用指数退避（10s 起步，上限 300s），超过最大重试次数后转入 {@code DEAD} 避免毒丸阻塞队列。</li>
 * </ul>
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxRelay {

    private static final int BATCH_SIZE = 20;
    private static final int MAX_RETRIES = 10;
    private static final long BASE_BACKOFF_SECONDS = 10L;
    private static final long MAX_BACKOFF_SECONDS = 300L;
    private static final long CONFIRM_TIMEOUT_SECONDS = 5L;

    private final OutboxEventMapper mapper;
    private final RabbitTemplate rabbitTemplate;
    private final OperationMetricsService metrics;
    private final TransactionTemplate transactionTemplate;

    @Value("${lotflow.outbox.relay-enabled:true}")
    private final boolean enabled;

    @Scheduled(fixedDelayString = "${lotflow.outbox.poll-delay:2000}")
    public void relay() {
        if (!enabled) {
            return;
        }
        relayBatch();
    }

    /**
     * 执行一轮 Outbox 中继（单条抢占 + 投递 + 提交），便于测试环境显式触发。
     *
     * @return 本轮处理的事件条数
     */
    public int relayBatch() {
        int processed = 0;
        for (int i = 0; i < BATCH_SIZE; i++) {
            Boolean handled = transactionTemplate.execute(status -> processNextEvent());
            if (!Boolean.TRUE.equals(handled)) {
                break;
            }
            processed++;
        }
        return processed;
    }

    private boolean processNextEvent() {
        // 每次仅锁定 1 条待投递事件并在单条 Confirm 后立即提交，将数据库连接占用控制在单次网络往返内。
        List<OutboxEventDO> rows = mapper.selectReady(1);
        if (rows.isEmpty()) {
            return false;
        }
        OutboxEventDO event = rows.get(0);
        try {
            CorrelationData correlation = new CorrelationData(event.getId().toString());
            // confirm ack 和 mandatory return 是不同可靠性信号，必须同时通过才算发布成功。
            rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, event.getEventType(),
                    event.getPayload(), message -> {
                        message.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                        message.getMessageProperties().setHeader("eventId", event.getId());
                        return message;
                    }, correlation);
            CorrelationData.Confirm confirm = correlation.getFuture().get(CONFIRM_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (confirm == null || !confirm.ack()) {
                throw new IllegalStateException("broker nack: " + (confirm == null ? "null" : confirm.reason()));
            }
            if (correlation.getReturned() != null) {
                throw new IllegalStateException("message returned: "
                        + correlation.getReturned().getReplyText());
            }
            event.setStatus("PUBLISHED");
            event.setPublishedAt(OffsetDateTime.now(ZoneOffset.UTC));
            event.setLastError(null);
            metrics.recordOutboxPublish("success");
        } catch (Exception exception) {
            if (exception instanceof InterruptedException) {
                // 中断标志必须保留，避免停机或线程池回收时继续处理后续事件。
                Thread.currentThread().interrupt();
            }
            int nextRetry = (event.getRetryCount() == null ? 0 : event.getRetryCount()) + 1;
            event.setRetryCount(nextRetry);
            event.setLastError(exception.getClass().getSimpleName());
            if (nextRetry >= MAX_RETRIES) {
                // 达到最大重试阈值转入 DEAD 死信终态，防止单条毒丸消息长期阻塞中继轮询。
                event.setStatus("DEAD");
                log.error("outbox event moved to DEAD after {} retries, eventId={}", nextRetry, event.getId());
            } else {
                long delaySeconds = Math.min(MAX_BACKOFF_SECONDS,
                        BASE_BACKOFF_SECONDS * (1L << Math.min(nextRetry - 1, 5)));
                event.setStatus("FAILED");
                event.setAvailableAt(OffsetDateTime.now(ZoneOffset.UTC).plusSeconds(delaySeconds));
                log.warn("outbox publish failed, eventId={}, retry={}, nextDelaySec={}",
                        event.getId(), nextRetry, delaySeconds);
            }
            metrics.recordOutboxPublish("failure");
        }
        mapper.updateById(event);
        return true;
    }
}
