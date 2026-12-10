package com.lotflow.service.impl;

import com.lotflow.ai.AiClient;
import com.lotflow.common.AfterCommit;
import com.lotflow.common.BusinessException;
import com.lotflow.common.ResultCode;
import com.lotflow.dto.AssistantApprovalDTO;
import com.lotflow.dto.AssistantStreamRequestDTO;
import com.lotflow.entity.AiApprovalActionDO;
import com.lotflow.entity.AiConversationDO;
import com.lotflow.entity.AiMessageDO;
import com.lotflow.entity.AuditLogDO;
import com.lotflow.entity.ListingDO;
import com.lotflow.entity.SaleChannelDO;
import com.lotflow.entity.enums.DomainEnums.AiApprovalActionType;
import com.lotflow.entity.enums.DomainEnums.AiApprovalStatus;
import com.lotflow.entity.enums.DomainEnums.AiMessageRole;
import com.lotflow.entity.enums.DomainEnums.ListingStatus;
import com.lotflow.entity.enums.DomainEnums.SaleChannelStatus;
import com.lotflow.mapper.AiApprovalActionMapper;
import com.lotflow.mapper.AiConversationMapper;
import com.lotflow.mapper.AiMessageMapper;
import com.lotflow.mapper.AuditLogMapper;
import com.lotflow.mapper.DatabaseTimeMapper;
import com.lotflow.mapper.ListingMapper;
import com.lotflow.mapper.SaleChannelMapper;
import com.lotflow.service.AiCopilotService;
import com.lotflow.vo.AiApprovalResultVO;
import com.lotflow.vo.AiConversationVO;
import com.lotflow.vo.AiMessageVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.Disposable;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * AI Copilot 流式代理、多轮对话持久化与 HITL 强一致审批执行实现。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiCopilotServiceImpl implements AiCopilotService {

    private static final long SSE_TIMEOUT_MS = 90_000L;
    private static final int MAX_CONVERSATION_LIMIT = 50;
    private static final int MAX_MESSAGE_LIMIT = 100;
    private static final int MAX_TITLE_LENGTH = 60;

    private static final Set<ListingStatus> PRICE_CHANGEABLE_STATUSES = Set.of(
            ListingStatus.DRAFT, ListingStatus.CHANGES_REQUIRED, ListingStatus.APPROVED,
            ListingStatus.SECKILL, ListingStatus.SHOP, ListingStatus.RETURNED);

    private static final Set<ListingStatus> TAKEDOWN_ALLOWED_STATUSES = Set.of(
            ListingStatus.DRAFT, ListingStatus.CHANGES_REQUIRED, ListingStatus.APPROVED,
            ListingStatus.SCHEDULED, ListingStatus.SECKILL, ListingStatus.SHOP,
            ListingStatus.WAITING_SELLER_DECISION, ListingStatus.RETURNED);

    private static final TypeReference<List<Map<String, Object>>> LIST_OF_MAP =
            new TypeReference<>() {
            };

    private final AiClient aiClient;
    private final AiConversationMapper conversationMapper;
    private final AiMessageMapper messageMapper;
    private final AiApprovalActionMapper approvalActionMapper;
    private final ListingMapper listingMapper;
    private final SaleChannelMapper saleChannelMapper;
    private final AuditLogMapper auditLogMapper;
    private final DatabaseTimeMapper timeMapper;
    private final ObjectMapper objectMapper;

    @Override
    public SseEmitter stream(long userId, AssistantStreamRequestDTO request) {
        String question = request.question().trim();
        AiConversationDO conversation = ensureConversation(userId, request.threadId(), question);
        String threadId = conversation.getThreadId();

        // 流开启前落库用户消息，确保刷新页面或中途断连仍可回溯提问记录。
        insertUserMessage(conversation, question);

        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        StreamAccumulator accumulator = new StreamAccumulator(conversation.getId(), threadId, userId);
        AtomicBoolean finished = new AtomicBoolean(false);

        Disposable subscription = aiClient.streamAssistant(userId, question, threadId)
                .subscribe(
                        event -> handleUpstreamEvent(emitter, accumulator, event),
                        error -> {
                            log.warn("upstream ai sse error, threadId={}, reason={}",
                                    threadId, error.getClass().getSimpleName());
                            if (finished.compareAndSet(false, true)) {
                                sendSafe(emitter, "error", Map.of(
                                        "code", ResultCode.AI_UNAVAILABLE.code(),
                                        "message", "AI 流式服务暂不可用"));
                                emitter.complete();
                            }
                        },
                        () -> {
                            if (finished.compareAndSet(false, true)) {
                                persistAssistantTurn(conversation, accumulator);
                                emitter.complete();
                            }
                        }
                );

        // 客户端点击停止生成或关闭标签页时立即释放 Reactor 订阅，反向触发 Python sse-starlette 取消模型生成止损。
        emitter.onCompletion(() -> {
            if (!subscription.isDisposed()) {
                subscription.dispose();
            }
        });
        emitter.onTimeout(() -> {
            log.info("sse emitter timed out, cancelling upstream, threadId={}", threadId);
            subscription.dispose();
            emitter.complete();
        });
        emitter.onError(ex -> {
            log.info("sse client disconnected, cancelling upstream, threadId={}", threadId);
            subscription.dispose();
        });
        return emitter;
    }

    @Transactional(readOnly = true)
    @Override
    public List<AiConversationVO> listConversations(long userId, int limit) {
        int bounded = Math.max(1, Math.min(limit, MAX_CONVERSATION_LIMIT));
        List<AiConversationDO> rows = conversationMapper.selectRecentByUser(userId, bounded);
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyList();
        }
        return rows.stream().map(AiConversationVO::from).toList();
    }

    @Transactional(readOnly = true)
    @Override
    public List<AiMessageVO> listMessages(long userId, String threadId) {
        AiConversationDO conversation = conversationMapper.selectByThreadId(threadId);
        if (conversation == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "AI 对话会话不存在");
        }
        if (!conversation.getUserId().equals(userId)) {
            // 会话历史严格按 userId 隔离，禁止跨账号枚举 threadId 读取他人对话。
            throw new BusinessException(ResultCode.FORBIDDEN, "无权查看该对话会话");
        }
        List<AiMessageDO> rows = messageMapper.selectByConversation(
                conversation.getId(), MAX_MESSAGE_LIMIT);
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyList();
        }
        return rows.stream().map(this::toMessageVO).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public AiApprovalResultVO resolveApproval(long userId, String threadId,
                                              AssistantApprovalDTO request) {
        // 行锁锁定审批提案，杜绝并发双击导致同一次改价或下架被重复执行。
        AiApprovalActionDO action = approvalActionMapper.selectLatestByThreadForUpdate(threadId);
        if (action == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "待审批操作不存在");
        }
        if (!action.getUserId().equals(userId)) {
            // 服务端强校验发起人与审批人一致，彻底阻断越权审批他人挂起线程。
            throw new BusinessException(ResultCode.FORBIDDEN, "无权审批该写操作提案");
        }
        if (action.getStatus() != AiApprovalStatus.PENDING) {
            throw new BusinessException(ResultCode.CONFLICT, "该写操作提案已处理，请勿重复提交");
        }

        OffsetDateTime now = timeMapper.now();
        if (!Boolean.TRUE.equals(request.approved())) {
            action.setStatus(AiApprovalStatus.REJECTED);
            action.setRejectReason(request.reason() == null || request.reason().isBlank()
                    ? "用户手动取消" : request.reason().trim());
            action.setExecutedAt(now);
            approvalActionMapper.updateById(action);
            appendSystemReceipt(action.getConversationId(), "已取消本次 AI 写操作提案，商品未发生任何变更。");
            AfterCommit.run(() -> safeResumePython(threadId, false));
            return new AiApprovalResultVO(
                    action.getId().toString(), threadId, action.getActionType().name(),
                    action.getStatus().name(),
                    action.getListingId() == null ? null : action.getListingId().toString(),
                    "已拒绝本次写操作提案", now);
        }

        if (action.getListingId() == null) {
            throw new BusinessException(ResultCode.INVALID_ARGUMENT, "提案缺少目标商品 ID，无法执行");
        }
        ListingDO listing = listingMapper.selectByIdForUpdate(action.getListingId());
        if (listing == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "目标商品不存在");
        }
        if (!listing.getSellerId().equals(userId)) {
            // 再次核验目标商品归属，防止提示词注入篡改 listingId 越权修改他人商品。
            throw new BusinessException(ResultCode.FORBIDDEN, "无权操作他人商品");
        }

        String summary = switch (action.getActionType()) {
            case PRICE_CHANGE -> executePriceChange(userId, listing, action);
            case TAKEDOWN -> executeTakedown(userId, listing);
        };

        action.setStatus(AiApprovalStatus.EXECUTED);
        action.setExecutedAt(now);
        approvalActionMapper.updateById(action);
        appendSystemReceipt(action.getConversationId(), summary);

        // 业务事务提交后再通知 Python LangGraph 执行 Command(resume="approved") 收尾检查点状态。
        AfterCommit.run(() -> safeResumePython(threadId, true));
        return new AiApprovalResultVO(
                action.getId().toString(), threadId, action.getActionType().name(),
                action.getStatus().name(), listing.getId().toString(), summary, now);
    }

    private String executePriceChange(long userId, ListingDO listing, AiApprovalActionDO action) {
        if (!PRICE_CHANGEABLE_STATUSES.contains(listing.getStatus())) {
            throw new BusinessException(ResultCode.CONFLICT,
                    "商品当前状态（" + listing.getStatus().name() + "）不允许通过助手改价");
        }
        BigDecimal targetPrice = extractTargetPrice(action.getPayloadJson());
        if (targetPrice.signum() <= 0) {
            throw new BusinessException(ResultCode.INVALID_ARGUMENT, "目标价格必须大于 0");
        }

        String beforePrice = listing.getStartPrice().toPlainString();
        if (listing.getStatus() == ListingStatus.SHOP) {
            if (targetPrice.compareTo(listing.getStartPrice()) > 0
                    || (listing.getSeckillPrice() != null
                    && targetPrice.compareTo(listing.getSeckillPrice()) > 0)) {
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                        "商城价不能高于起拍价或秒杀价");
            }
            listing.setShopPrice(targetPrice);
            updateActiveChannelPrice(listing.getId(), targetPrice);
        } else {
            if (listing.getSeckillPrice() != null && targetPrice.compareTo(listing.getSeckillPrice()) < 0) {
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                        "新起拍价不能低于已设置的秒杀价（" + listing.getSeckillPrice().toPlainString() + "）");
            }
            if (listing.getShopPrice() != null && targetPrice.compareTo(listing.getShopPrice()) < 0) {
                throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                        "新起拍价不能低于已设置的商城价（" + listing.getShopPrice().toPlainString() + "）");
            }
            listing.setStartPrice(targetPrice);
        }
        listingMapper.updateById(listing);
        writeAudit(userId, "AI_HITL_PRICE_CHANGE", listing.getId(),
                beforePrice, targetPrice.toPlainString(), "AI Copilot HITL 审批通过改价");
        return "已将商品《" + listing.getTitle() + "》价格由 ¥" + beforePrice
                + " 调整为 ¥" + targetPrice.toPlainString() + "。";
    }

    private String executeTakedown(long userId, ListingDO listing) {
        if (!TAKEDOWN_ALLOWED_STATUSES.contains(listing.getStatus())) {
            throw new BusinessException(ResultCode.CONFLICT,
                    "商品当前状态（" + listing.getStatus().name() + "）不允许直接下架");
        }
        String beforeStatus = listing.getStatus().name();
        listing.setStatus(ListingStatus.CANCELLED);
        listingMapper.updateById(listing);
        SaleChannelDO activeChannel = saleChannelMapper.selectActiveForUpdate(listing.getId());
        if (activeChannel != null) {
            activeChannel.setStatus(SaleChannelStatus.CANCELLED);
            saleChannelMapper.updateById(activeChannel);
        }
        writeAudit(userId, "AI_HITL_TAKEDOWN", listing.getId(),
                beforeStatus, ListingStatus.CANCELLED.name(), "AI Copilot HITL 审批通过下架");
        return "已将商品《" + listing.getTitle() + "》成功下架（原状态：" + beforeStatus + "）。";
    }

    private void updateActiveChannelPrice(long listingId, BigDecimal price) {
        SaleChannelDO channel = saleChannelMapper.selectActiveForUpdate(listingId);
        if (channel != null && channel.getStatus() == SaleChannelStatus.ACTIVE) {
            channel.setPrice(price);
            saleChannelMapper.updateById(channel);
        }
    }

    private BigDecimal extractTargetPrice(String payloadJson) {
        try {
            JsonNode root = objectMapper.readTree(payloadJson == null ? "{}" : payloadJson);
            String raw = root.path("targetPrice").asString("");
            if (raw.isBlank()) {
                throw new BusinessException(ResultCode.INVALID_ARGUMENT, "改价提案缺少目标价格");
            }
            return new BigDecimal(raw.trim()).setScale(2, RoundingMode.UNNECESSARY);
        } catch (BusinessException exception) {
            throw exception;
        } catch (JacksonException | NumberFormatException | ArithmeticException exception) {
            throw new BusinessException(ResultCode.INVALID_ARGUMENT, "目标价格格式必须为合法两位小数");
        }
    }

    private AiConversationDO ensureConversation(long userId, String requestedThreadId, String question) {
        if (requestedThreadId != null && !requestedThreadId.isBlank()) {
            AiConversationDO existing = conversationMapper.selectByThreadId(requestedThreadId.trim());
            if (existing != null) {
                if (!existing.getUserId().equals(userId)) {
                    throw new BusinessException(ResultCode.FORBIDDEN, "无权续聊他人的对话线程");
                }
                return existing;
            }
        }
        String threadId = (requestedThreadId != null && !requestedThreadId.isBlank())
                ? requestedThreadId.trim()
                : UUID.randomUUID().toString().replace("-", "");
        AiConversationDO created = new AiConversationDO();
        created.setThreadId(threadId);
        created.setUserId(userId);
        created.setTitle(truncate(question, MAX_TITLE_LENGTH));
        created.setMessageCount(0);
        created.setLastMessageAt(OffsetDateTime.now(ZoneOffset.UTC));
        conversationMapper.insert(created);
        return created;
    }

    private void insertUserMessage(AiConversationDO conversation, String question) {
        AiMessageDO msg = new AiMessageDO();
        msg.setConversationId(conversation.getId());
        msg.setRole(AiMessageRole.USER);
        msg.setContent(question);
        msg.setCitationsJson("[]");
        msg.setTraceStepsJson("[]");
        msg.setCacheHit(false);
        messageMapper.insert(msg);

        conversation.setMessageCount((conversation.getMessageCount() == null ? 0 : conversation.getMessageCount()) + 1);
        conversation.setLastMessageAt(OffsetDateTime.now(ZoneOffset.UTC));
        conversationMapper.updateById(conversation);
    }

    private void handleUpstreamEvent(SseEmitter emitter, StreamAccumulator acc,
                                     ServerSentEvent<String> event) {
        String eventName = event.event() == null || event.event().isBlank() ? "message" : event.event();
        String rawData = event.data();
        if (rawData == null) {
            return;
        }
        acc.record(eventName, rawData, objectMapper);
        try {
            emitter.send(SseEmitter.event()
                    .name(eventName)
                    .data(rawData, MediaType.APPLICATION_JSON));
        } catch (IOException exception) {
            // 客户端已主动断开连接，由 emitter.onError 触发上游取消止损。
            emitter.completeWithError(exception);
        }
    }

    private void persistAssistantTurn(AiConversationDO conversation, StreamAccumulator acc) {
        try {
            String content = acc.content();
            if (content.isBlank()) {
                return;
            }
            AiMessageDO assistantMsg = new AiMessageDO();
            assistantMsg.setConversationId(conversation.getId());
            assistantMsg.setRole(AiMessageRole.ASSISTANT);
            assistantMsg.setContent(content);
            assistantMsg.setIntent(acc.intent);
            assistantMsg.setCitationsJson(toJson(acc.citations));
            assistantMsg.setTraceStepsJson(toJson(acc.traceSteps));
            assistantMsg.setModelName(acc.modelName);
            assistantMsg.setPromptTokens(acc.promptTokens);
            assistantMsg.setCompletionTokens(acc.completionTokens);
            assistantMsg.setLatencyMs(acc.latencyMs);
            assistantMsg.setCacheHit(acc.cacheHit);
            assistantMsg.setTraceId(acc.traceId);
            messageMapper.insert(assistantMsg);

            conversation.setLastIntent(acc.intent);
            conversation.setMessageCount(
                    (conversation.getMessageCount() == null ? 0 : conversation.getMessageCount()) + 1);
            conversation.setLastMessageAt(OffsetDateTime.now(ZoneOffset.UTC));
            conversationMapper.updateById(conversation);

            if (acc.interruptPayload != null) {
                persistPendingApproval(conversation, acc.interruptPayload);
            }
        } catch (RuntimeException exception) {
            log.warn("failed to persist ai copilot turn, threadId={}", conversation.getThreadId(), exception);
        }
    }

    private void persistPendingApproval(AiConversationDO conversation, JsonNode payload) {
        String rawAction = payload.path("action").asString("").trim().toUpperCase(Locale.ROOT);
        AiApprovalActionType actionType = "TAKEDOWN".equals(rawAction)
                ? AiApprovalActionType.TAKEDOWN : AiApprovalActionType.PRICE_CHANGE;
        Long listingId = payload.hasNonNull("listingId") ? payload.path("listingId").asLong() : null;

        // 同一线程如果残留未审批旧提案，先收敛为 REJECTED，确保单线程仅一条 PENDING 提案。
        AiApprovalActionDO previous = approvalActionMapper.selectLatestByThreadForUpdate(
                conversation.getThreadId());
        if (previous != null && previous.getStatus() == AiApprovalStatus.PENDING) {
            previous.setStatus(AiApprovalStatus.REJECTED);
            previous.setRejectReason("已被同线程新提案替代");
            approvalActionMapper.updateById(previous);
        }

        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("action", actionType.name());
        snapshot.put("listingId", listingId);
        snapshot.put("targetPrice", payload.path("targetPrice").asString(null));
        snapshot.put("reason", payload.path("reason").asString(""));

        AiApprovalActionDO action = new AiApprovalActionDO();
        action.setThreadId(conversation.getThreadId());
        action.setConversationId(conversation.getId());
        action.setUserId(conversation.getUserId());
        action.setListingId(listingId);
        action.setActionType(actionType);
        action.setPayloadJson(toJson(snapshot));
        action.setStatus(AiApprovalStatus.PENDING);
        approvalActionMapper.insert(action);
    }

    private void appendSystemReceipt(long conversationId, String content) {
        AiMessageDO receipt = new AiMessageDO();
        receipt.setConversationId(conversationId);
        receipt.setRole(AiMessageRole.ASSISTANT);
        receipt.setContent(content);
        receipt.setIntent("trade_action");
        receipt.setCitationsJson("[]");
        receipt.setTraceStepsJson("[]");
        receipt.setCacheHit(false);
        messageMapper.insert(receipt);
    }

    private void safeResumePython(String threadId, boolean approved) {
        try {
            aiClient.resumeApproval(threadId, approved);
        } catch (RuntimeException exception) {
            // 数据库业务写操作与审批表状态已经原子落库，Python 检查点恢复失败仅记告警，不回滚已提交业务事实。
            log.warn("resume python approval checkpoint failed, threadId={}, approved={}",
                    threadId, approved, exception);
        }
    }

    private void writeAudit(long actorId, String action, long listingId,
                            String beforeState, String afterState, String reason) {
        AuditLogDO audit = new AuditLogDO();
        audit.setActorId(actorId);
        audit.setSubjectUserId(actorId);
        audit.setAction(action);
        audit.setResourceType("LISTING");
        audit.setResourceId(listingId);
        audit.setBeforeState(beforeState);
        audit.setAfterState(afterState);
        audit.setReason(reason);
        auditLogMapper.insert(audit);
    }

    private AiMessageVO toMessageVO(AiMessageDO row) {
        return new AiMessageVO(
                row.getId().toString(),
                row.getRole().name(),
                row.getContent(),
                row.getIntent(),
                parseList(row.getCitationsJson()),
                parseList(row.getTraceStepsJson()),
                row.getModelName(),
                row.getPromptTokens(),
                row.getCompletionTokens(),
                row.getLatencyMs(),
                Boolean.TRUE.equals(row.getCacheHit()),
                row.getTraceId(),
                row.getCreateTime()
        );
    }

    private List<Map<String, Object>> parseList(String raw) {
        if (raw == null || raw.isBlank()) {
            return Collections.emptyList();
        }
        try {
            List<Map<String, Object>> parsed = objectMapper.readValue(raw, LIST_OF_MAP);
            return parsed == null ? Collections.emptyList() : parsed;
        } catch (JacksonException exception) {
            return Collections.emptyList();
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JacksonException exception) {
            return "[]";
        }
    }

    private void sendSafe(SseEmitter emitter, String eventName, Object payload) {
        try {
            emitter.send(SseEmitter.event().name(eventName).data(payload, MediaType.APPLICATION_JSON));
        } catch (IOException ignored) {
            // 客户端断开时无需再向已关闭响应流写入错误事件。
        }
    }

    private String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static final class StreamAccumulator {
        final long conversationId;
        final String threadId;
        final long userId;
        final StringBuilder buffer = new StringBuilder();
        final List<Map<String, Object>> citations = new ArrayList<>();
        final List<Map<String, Object>> traceSteps = new ArrayList<>();
        String intent;
        String modelName;
        Integer promptTokens;
        Integer completionTokens;
        Long latencyMs;
        boolean cacheHit;
        String traceId;
        JsonNode interruptPayload;

        StreamAccumulator(long conversationId, String threadId, long userId) {
            this.conversationId = conversationId;
            this.threadId = threadId;
            this.userId = userId;
        }

        void record(String eventName, String rawData, ObjectMapper mapper) {
            try {
                JsonNode node = mapper.readTree(rawData);
                switch (eventName) {
                    case "route" -> this.intent = node.path("intent").asString(this.intent);
                    case "step" -> {
                        Map<String, Object> step = new LinkedHashMap<>();
                        step.put("node", node.path("node").asString(""));
                        step.put("label", node.path("label").asString(""));
                        if (node.hasNonNull("detail")) {
                            step.put("detail", node.path("detail").asString(""));
                        }
                        this.traceSteps.add(step);
                    }
                    case "token" -> this.buffer.append(node.path("delta").asString(""));
                    case "citation" -> {
                        JsonNode items = node.path("items");
                        if (items.isArray()) {
                            for (JsonNode item : items) {
                                Map<String, Object> entry = new LinkedHashMap<>();
                                entry.put("code", item.path("code").asString(""));
                                entry.put("title", item.path("title").asString(""));
                                entry.put("sourcePath", item.path("sourcePath").asString(""));
                                entry.put("excerpt", item.path("excerpt").asString(""));
                                this.citations.add(entry);
                            }
                        }
                    }
                    case "interrupt" -> this.interruptPayload = node;
                    case "done" -> {
                        if (node.hasNonNull("intent")) {
                            this.intent = node.path("intent").asString(this.intent);
                        }
                        JsonNode meta = node.path("meta");
                        this.modelName = meta.path("model").asString(null);
                        this.promptTokens = meta.hasNonNull("promptTokens")
                                ? meta.path("promptTokens").asInt() : null;
                        this.completionTokens = meta.hasNonNull("completionTokens")
                                ? meta.path("completionTokens").asInt() : null;
                        this.latencyMs = meta.hasNonNull("latencyMs")
                                ? meta.path("latencyMs").asLong() : null;
                        this.cacheHit = meta.path("cacheHit").asBoolean(false);
                        this.traceId = meta.path("traceId").asString(null);
                    }
                    default -> {
                        // 其他控制事件不参与正文落库。
                    }
                }
            } catch (JacksonException ignored) {
                // 非 JSON 保活帧直接忽略。
            }
        }

        String content() {
            return buffer.toString().trim();
        }
    }
}
