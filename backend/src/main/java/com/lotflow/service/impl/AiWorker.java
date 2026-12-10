package com.lotflow.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lotflow.ai.AiClient;
import com.lotflow.ai.chat.ChatRiskAiResult;
import com.lotflow.ai.listing.ListingDraftAiResult;
import com.lotflow.ai.review.ReviewPolicy;
import com.lotflow.ai.review.ReviewRiskAiResult;
import com.lotflow.ai.risk.DisputeSummaryAiResult;
import com.lotflow.ai.seller.SellerAnalysisAiResult;
import com.lotflow.dto.ListingDraftRequestDTO;
import com.lotflow.dto.SellerAnalysisRequestDTO;
import com.lotflow.entity.AuctionDO;
import com.lotflow.entity.ListingDO;
import com.lotflow.entity.ListingImageDO;
import com.lotflow.entity.ListingReviewDO;
import com.lotflow.entity.MessageDO;
import com.lotflow.entity.OrderDO;
import com.lotflow.entity.OrderDisputeDO;
import com.lotflow.mapper.AuctionMapper;
import com.lotflow.mapper.ListingMapper;
import com.lotflow.mapper.ListingReviewMapper;
import com.lotflow.mapper.MessageMapper;
import com.lotflow.mapper.OrderDisputeMapper;
import com.lotflow.mapper.OrderMapper;
import com.lotflow.service.AiResultService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * AI 异步任务执行器：组装业务上下文、调用 Python AI 服务并校验落库，所有查库结果均做显式判空防御。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiWorker {

    private static final String PROMPT_VERSION = "v1";

    private final AiClient aiClient;
    private final AiResultService resultService;
    private final Validator validator;
    private final ListingMapper listingMapper;
    private final ListingReviewMapper listingReviewMapper;
    private final MessageMapper messageMapper;
    private final OrderMapper orderMapper;
    private final OrderDisputeMapper orderDisputeMapper;
    private final AuctionMapper auctionMapper;
    private final ListingImageJsonCodec imageCodec;
    private final ReviewPolicy reviewPolicy;

    public void listingDraft(long taskId, ListingDraftRequestDTO request) {
        try {
            // 任务状态先置 RUNNING 再调用模型，运营后台能区分排队、执行和最终失败。
            resultService.markRunning(taskId);
            Map<String, Object> input = new LinkedHashMap<>();
            input.put("description", request.sellerDescription());
            input.put("imageKeys", request.imageKeys() == null ? List.of() : request.imageKeys());
            var call = aiClient.task("listing-draft", taskId, input, ListingDraftAiResult.class);
            validate(call.data());
            resultService.completeListingDraft(taskId, call.data(), call.meta(), PROMPT_VERSION);
        } catch (RuntimeException exception) {
            fail(taskId, exception);
        }
    }

    public void review(long taskId, long listingId, long reviewGeneration) {
        try {
            resultService.markRunning(taskId);
            ListingDO listing = listingMapper.selectById(listingId);
            ListingReviewDO currentReview = listing == null || listing.getCurrentReviewId() == null
                    ? null : listingReviewMapper.selectById(listing.getCurrentReviewId());
            if (listing == null || currentReview == null
                    || !Objects.equals(currentReview.getGenerationNo(), reviewGeneration)) {
                // 旧 generation 的延迟消息直接结束，不能对新提交内容产生风险标签。
                resultService.fail(taskId, "REVIEW_GENERATION_STALE");
                return;
            }
            List<ListingImageDO> images = imageCodec.read(listing);
            Map<String, Object> input = new LinkedHashMap<>();
            input.put("title", listing.getTitle());
            input.put("description", listing.getDescription());
            input.put("category", listing.getCategoryCode());
            input.put("condition", listing.getConditionCode());
            input.put("defects", listing.getDefects() == null ? "" : listing.getDefects());
            // 只把图片数量与对象键交给模型，内网不可达的 URL 传过去也没有意义。
            input.put("imageCount", images.size());
            input.put("imageKeys", images.stream().map(ListingImageDO::getObjectKey).toList());
            var call = aiClient.task("review-risk", taskId, input, ReviewRiskAiResult.class);
            validate(call.data());
            // AI 只提供风险标签和证据；只有图片完整、无命中规则且 ReviewPolicy 通过时才具备自动审核资格。
            boolean policyEligible = (call.data().matchedRules() == null
                    || call.data().matchedRules().isEmpty())
                    && !images.isEmpty()
                    && reviewPolicy.allowsAutoApproval(listing, images.size());
            resultService.completeReview(taskId, listingId, reviewGeneration, call.data(),
                    call.meta(), PROMPT_VERSION, policyEligible);
        } catch (RuntimeException exception) {
            fail(taskId, exception);
        }
    }

    public void chatRisk(long taskId, long messageId) {
        try {
            resultService.markRunning(taskId);
            MessageDO message = messageMapper.selectById(messageId);
            if (message == null) {
                // 消息已被逻辑删除或不存在时直接收敛为失败，避免触发无意义的 RabbitMQ 重试和 NPE。
                resultService.fail(taskId, "MESSAGE_NOT_FOUND");
                return;
            }
            Map<String, Object> input = Map.of("content", message.getContent());
            var call = aiClient.task("chat-risk", taskId, input, ChatRiskAiResult.class);
            validate(call.data());
            // 聊天风险只写入风险标签和人工复核标记，AI 不会自动封号、删除消息或阻断交易。
            resultService.completeChatRisk(taskId, messageId, call.data(), call.meta(),
                    PROMPT_VERSION);
        } catch (RuntimeException exception) {
            fail(taskId, exception);
        }
    }

    public void sellerAnalysis(long taskId, SellerAnalysisRequestDTO request) {
        try {
            resultService.markRunning(taskId);
            ListingDO listing = listingMapper.selectById(request.listingId());
            if (listing == null) {
                resultService.fail(taskId, "LISTING_NOT_FOUND");
                return;
            }
            Long orderCount = orderMapper.selectCount(
                    new LambdaQueryWrapper<OrderDO>()
                            .eq(OrderDO::getListingId, listing.getId()));
            AuctionDO auction = auctionMapper.selectOne(
                    new LambdaQueryWrapper<AuctionDO>()
                            .eq(AuctionDO::getListingId, listing.getId())
                            .orderByDesc(AuctionDO::getId)
                            .last("limit 1"));
            Map<String, Object> input = new LinkedHashMap<>();
            input.put("listingTitle", listing.getTitle());
            input.put("status", listing.getStatus().name());
            input.put("orderCount", orderCount);
            input.put("startPrice", listing.getStartPrice());
            input.put("auctionCurrentPrice", auction == null ? "" : auction.getCurrentPrice());
            var call = aiClient.task("seller-analysis", taskId, input, SellerAnalysisAiResult.class);
            validate(call.data());
            // 商家经营任务只生成建议，不直接改价、重新上架或发送买家消息。
            resultService.completeGeneric(taskId, call.data(), call.meta(), PROMPT_VERSION);
        } catch (RuntimeException exception) {
            fail(taskId, exception);
        }
    }

    public void disputeSummary(long taskId, long orderId) {
        try {
            resultService.markRunning(taskId);
            OrderDO order = orderMapper.selectById(orderId);
            if (order == null) {
                resultService.fail(taskId, "ORDER_NOT_FOUND");
                return;
            }
            OrderDisputeDO dispute = orderDisputeMapper.selectLatestByOrder(orderId);
            Map<String, Object> input = new LinkedHashMap<>();
            input.put("orderStatus", order.getStatus().name());
            input.put("reason", dispute == null || dispute.getReason() == null ? "" : dispute.getReason());
            input.put("evidence", dispute == null || dispute.getEvidence() == null ? "" : dispute.getEvidence());
            input.put("shippedAt", String.valueOf(order.getShippedAt()));
            var call = aiClient.task("dispute-summary", taskId, input, DisputeSummaryAiResult.class);
            validate(call.data());
            // 争议摘要只整理证据和时间线，退款、赔付和争议结论仍由运营人员决定。
            resultService.completeGeneric(taskId, call.data(), call.meta(), PROMPT_VERSION);
        } catch (RuntimeException exception) {
            fail(taskId, exception);
        }
    }

    private <T> void validate(T value) {
        if (value == null) {
            throw new IllegalArgumentException("AI structured output is null");
        }
        Set<ConstraintViolation<T>> violations = validator.validate(value);
        if (!violations.isEmpty()) {
            // 模型输出必须先通过 Bean Validation，非法结构不能进入业务状态转换。
            throw new IllegalArgumentException("AI structured output validation failed");
        }
    }

    private void fail(long taskId, RuntimeException exception) {
        // 任务失败单独提交 FALLBACK，再向消费者抛出，让 RabbitMQ 按统一策略重试并最终进入死信队列。
        log.warn("ai task failed, taskId={}, reason={}", taskId, exception.getClass().getSimpleName());
        resultService.fail(taskId, exception.getClass().getSimpleName());
        throw exception;
    }
}
