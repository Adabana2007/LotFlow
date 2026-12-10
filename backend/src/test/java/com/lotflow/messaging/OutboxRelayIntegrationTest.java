package com.lotflow.messaging;

import com.lotflow.IntegrationTestSupport;
import com.lotflow.entity.OutboxEventDO;
import com.lotflow.mapper.OutboxEventMapper;
import com.lotflow.service.OperationMetricsService;
import com.lotflow.service.OutboxService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

/**
 * 事务发件箱（OutboxRelay）投递成功、Broker Nack 指数退避与毒丸 DEAD 终态集成测试。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
class OutboxRelayIntegrationTest extends IntegrationTestSupport {

    @Autowired
    private OutboxService outboxService;

    @Autowired
    private OutboxEventMapper outboxEventMapper;

    @Autowired
    private OperationMetricsService operationMetricsService;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    @DisplayName("Publisher Confirm ACK 后标记 PUBLISHED；Broker NACK 进入指数退避；超最大重试转 DEAD")
    void relayTransitionsPublishRetryAndDeadLetter() {
        transactionTemplate.executeWithoutResult(status ->
                outboxService.append("test.outbox.ack", "order", 1001L, Map.of("step", "ack")));
        Long ackEventId = latestEventIdByType("test.outbox.ack");

        RabbitTemplate ackTemplate = mock(RabbitTemplate.class);
        doAnswer(invocation -> {
            CorrelationData cd = invocation.getArgument(4);
            cd.getFuture().complete(new CorrelationData.Confirm(true, null));
            return null;
        }).when(ackTemplate).convertAndSend(anyString(), anyString(), any(Object.class),
                any(MessagePostProcessor.class), any(CorrelationData.class));

        OutboxRelay ackRelay = new OutboxRelay(outboxEventMapper, ackTemplate,
                operationMetricsService, transactionTemplate, true);
        int processed = ackRelay.relayBatch();
        assertThat(processed).isGreaterThanOrEqualTo(1);

        OutboxEventDO published = outboxEventMapper.selectById(ackEventId);
        assertThat(published.getStatus()).isEqualTo("PUBLISHED");
        assertThat(published.getPublishedAt()).isNotNull();

        // 模拟 Broker NACK：首次失败进入 FAILED 且退避 availableAt > now
        transactionTemplate.executeWithoutResult(status ->
                outboxService.append("test.outbox.nack", "order", 1002L, Map.of("step", "nack")));
        Long nackEventId = latestEventIdByType("test.outbox.nack");

        RabbitTemplate nackTemplate = mock(RabbitTemplate.class);
        doAnswer(invocation -> {
            CorrelationData cd = invocation.getArgument(4);
            cd.getFuture().complete(new CorrelationData.Confirm(false, "queue full"));
            return null;
        }).when(nackTemplate).convertAndSend(anyString(), anyString(), any(Object.class),
                any(MessagePostProcessor.class), any(CorrelationData.class));

        OutboxRelay nackRelay = new OutboxRelay(outboxEventMapper, nackTemplate,
                operationMetricsService, transactionTemplate, true);
        nackRelay.relayBatch();

        OutboxEventDO failedOnce = outboxEventMapper.selectById(nackEventId);
        assertThat(failedOnce.getStatus()).isEqualTo("FAILED");
        assertThat(failedOnce.getRetryCount()).isEqualTo(1);
        assertThat(failedOnce.getAvailableAt()).isAfter(OffsetDateTime.now(ZoneOffset.UTC).plusSeconds(5));

        // 模拟达到最大重试阈值（retryCount=9 再次失败）转入 DEAD 终态
        failedOnce.setRetryCount(9);
        failedOnce.setAvailableAt(OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(1));
        outboxEventMapper.updateById(failedOnce);

        nackRelay.relayBatch();
        OutboxEventDO deadEvent = outboxEventMapper.selectById(nackEventId);
        assertThat(deadEvent.getStatus()).isEqualTo("DEAD");
        assertThat(deadEvent.getRetryCount()).isEqualTo(10);
    }

    private Long latestEventIdByType(String eventType) {
        return outboxEventMapper.selectList(
                        new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<OutboxEventDO>()
                                .eq(OutboxEventDO::getEventType, eventType)
                                .orderByDesc(OutboxEventDO::getId)
                                .last("limit 1"))
                .get(0)
                .getId();
    }
}
