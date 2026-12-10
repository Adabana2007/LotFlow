package com.lotflow.service;

import com.lotflow.IntegrationTestSupport;
import com.lotflow.common.BusinessException;
import com.lotflow.common.ResultCode;
import com.lotflow.dto.AssistantApprovalDTO;
import com.lotflow.dto.AssistantStreamRequestDTO;
import com.lotflow.entity.ListingDO;
import com.lotflow.entity.enums.DomainEnums.ListingStatus;
import com.lotflow.vo.AiApprovalResultVO;
import com.lotflow.vo.AiConversationVO;
import com.lotflow.vo.AiMessageVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * AI Copilot SSE 流式持久化、跨用户会话隔离与 HITL 强一致审批闭环（WireMock 模拟 ai-service）集成测试。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
class AiCopilotHitlIntegrationTest extends IntegrationTestSupport {

    @Autowired
    private AiCopilotService aiCopilotService;

    @Test
    @DisplayName("SSE 流式落库 + 跨用户越权拦截 + HITL 审批真实原子改价 + 防重复审批")
    void ssePersistenceAndHitlPriceChangeClosedLoop() throws Exception {
        long sellerA = createUserWithWallet("HITL卖家A", new BigDecimal("1000.00"));
        long attackerB = createUserWithWallet("越权用户B", new BigDecimal("1000.00"));
        ListingDO draft = insertListing(sellerA, ListingStatus.DRAFT,
                new BigDecimal("1500.00"), new BigDecimal("1100.00"), new BigDecimal("1000.00"));

        String threadId = "th-wm-" + UUID.randomUUID().toString().substring(0, 8);
        String sseBody = ""
                + "event: route\n"
                + "data: {\"intent\":\"trade_action\",\"threadId\":\"" + threadId + "\"}\n\n"
                + "event: step\n"
                + "data: {\"node\":\"plan_action\",\"label\":\"生成写操作确认计划\"}\n\n"
                + "event: token\n"
                + "data: {\"delta\":\"已为你生成改价审批计划，请在下方卡片确认。\"}\n\n"
                + "event: interrupt\n"
                + "data: {\"threadId\":\"" + threadId + "\",\"actionType\":\"PRICE_CHANGE\","
                + "\"listingId\":" + draft.getId() + ",\"targetPrice\":\"1200.00\","
                + "\"reason\":\"下调起拍价提升竞拍热度\"}\n\n"
                + "event: done\n"
                + "data: {\"status\":\"awaiting_approval\",\"threadId\":\"" + threadId + "\","
                + "\"intent\":\"trade_action\",\"meta\":{\"model\":\"deepseek-chat\","
                + "\"promptTokens\":128,\"completionTokens\":42,\"latencyMs\":310,\"cacheHit\":false}}\n\n";

        AI_WIREMOCK.stubFor(post(urlEqualTo("/v1/ai/assistant/stream"))
                .withHeader("X-Internal-Token", equalTo("test-internal-token"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/event-stream;charset=UTF-8")
                        .withBody(sseBody)));

        AI_WIREMOCK.stubFor(post(urlEqualTo("/v1/ai/assistant/approvals/" + threadId))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"threadId\":\"" + threadId + "\",\"status\":\"approved\"}")));

        SseEmitter emitter = aiCopilotService.stream(sellerA,
                new AssistantStreamRequestDTO("帮我把拍品起拍价改为 1200 元", threadId));
        assertThat(emitter).isNotNull();

        // 在非 Servlet 容器直调场景下，轮询等待 Reactor 异步消费完 WireMock SSE 并落库助手消息
        List<AiMessageVO> messages = waitForPersistedMessages(sellerA, threadId, 2);

        // 校验多轮会话与消息（含轨迹与 Token）已持久化
        List<AiConversationVO> conversations = aiCopilotService.listConversations(sellerA, 10);
        assertThat(conversations).anyMatch(c -> threadId.equals(c.threadId()));
        assertThat(messages).hasSize(2);
        assertThat(messages.get(1).promptTokens()).isEqualTo(128);
        assertThat(messages.get(1).completionTokens()).isEqualTo(42);

        // 越权校验 1：用户 B 读取用户 A 会话消息 -> 403
        assertThatThrownBy(() -> aiCopilotService.listMessages(attackerB, threadId))
                .isInstanceOf(BusinessException.class)
                .extracting("resultCode")
                .isEqualTo(ResultCode.FORBIDDEN);

        // 越权校验 2：用户 B 伪造审批 -> 403
        assertThatThrownBy(() -> aiCopilotService.resolveApproval(attackerB, threadId,
                new AssistantApprovalDTO(true, "越权测试")))
                .isInstanceOf(BusinessException.class)
                .extracting("resultCode")
                .isEqualTo(ResultCode.FORBIDDEN);

        // 真实卖家批准 HITL：数据库原子修改起拍价并 AfterCommit 回调 Python resume
        AiApprovalResultVO result = aiCopilotService.resolveApproval(sellerA, threadId,
                new AssistantApprovalDTO(true, "卖家确认降价"));
        assertThat(result.status()).isEqualTo("EXECUTED");
        assertThat(result.listingId()).isEqualTo(draft.getId().toString());

        ListingDO updatedListing = listingMapper.selectById(draft.getId());
        assertThat(updatedListing.getStartPrice()).isEqualByComparingTo("1200.00");

        // 校验 WireMock 收到了 AfterCommit 触发的 resume 回调
        AI_WIREMOCK.verify(1, postRequestedFor(urlEqualTo("/v1/ai/assistant/approvals/" + threadId)));

        // 防重放校验：同一审批记录再次提交 -> 409 CONFLICT
        assertThatThrownBy(() -> aiCopilotService.resolveApproval(attackerB, threadId,
                new AssistantApprovalDTO(true, "越权防重放")))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> aiCopilotService.resolveApproval(sellerA, threadId,
                new AssistantApprovalDTO(true, "重复点击")))
                .isInstanceOf(BusinessException.class)
                .extracting("resultCode")
                .isEqualTo(ResultCode.CONFLICT);
    }

    private List<AiMessageVO> waitForPersistedMessages(long userId, String threadId, int expectedSize)
            throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        List<AiMessageVO> messages = List.of();
        while (System.nanoTime() < deadline) {
            messages = aiCopilotService.listMessages(userId, threadId);
            if (messages.size() >= expectedSize) {
                return messages;
            }
            Thread.sleep(100L);
        }
        return messages;
    }
}
