package com.lotflow.controller;

import com.lotflow.ai.AiClient;
import com.lotflow.common.BusinessException;
import com.lotflow.common.ResultCode;
import com.lotflow.dto.AssistantApprovalDTO;
import com.lotflow.dto.AssistantQueryDTO;
import com.lotflow.dto.AssistantStreamRequestDTO;
import com.lotflow.dto.DisputeSummaryRequestDTO;
import com.lotflow.dto.ListingDraftRequestDTO;
import com.lotflow.dto.SellerAnalysisRequestDTO;
import com.lotflow.entity.ListingDO;
import com.lotflow.entity.OrderDO;
import com.lotflow.mapper.ListingMapper;
import com.lotflow.mapper.OrderMapper;
import com.lotflow.security.CurrentUser;
import com.lotflow.service.AiCopilotService;
import com.lotflow.service.AiTaskService;
import com.lotflow.vo.AiApprovalResultVO;
import com.lotflow.vo.AiConversationVO;
import com.lotflow.vo.AiMessageVO;
import com.lotflow.vo.AiTaskVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

/**
 * AI 异步结构化任务、旗舰 AI Copilot 流式多轮对话与 HITL 审批执行接口。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@RestController
@RequestMapping("/api/v1/ai")
@RequiredArgsConstructor
public class AiController {

    private final AiTaskService taskService;
    private final AiClient aiClient;
    private final AiCopilotService copilotService;
    private final ListingMapper listingMapper;
    private final OrderMapper orderMapper;
    private final CurrentUser currentUser;

    @PostMapping("/listing-drafts")
    public ResponseEntity<Map<String, String>> listingDraft(
            @Valid @RequestBody ListingDraftRequestDTO request) {
        long id = taskService.submitListingDraft(currentUser.id(), request);
        // 发布草稿依赖模型且可能较慢，接口只返回 202 和 taskId，客户端轮询任务状态。
        return ResponseEntity.accepted().body(Map.of("taskId", Long.toString(id)));
    }

    @GetMapping("/tasks/{taskId}")
    public AiTaskVO task(@PathVariable long taskId) {
        // 普通用户只能查看自己的 AI 任务，管理员可通过统一任务查询接口排查失败。
        return taskService.get(currentUser.id(), currentUser.hasRole("ADMIN"), taskId);
    }

    @PostMapping("/assistant/queries")
    public AiClient.AssistantAnswer assistant(@Valid @RequestBody AssistantQueryDTO request) {
        // 兼容旧版一次性问答接口；新前端统一走 /assistant/stream。
        return aiClient.assistant(currentUser.id(), request.question());
    }

    @PostMapping(value = "/assistant/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamAssistant(@Valid @RequestBody AssistantStreamRequestDTO request) {
        return copilotService.stream(currentUser.id(), request);
    }

    @GetMapping("/assistant/conversations")
    public List<AiConversationVO> conversations(
            @RequestParam(defaultValue = "20") int limit) {
        return copilotService.listConversations(currentUser.id(), limit);
    }

    @GetMapping("/assistant/conversations/{threadId}/messages")
    public List<AiMessageVO> conversationMessages(@PathVariable String threadId) {
        return copilotService.listMessages(currentUser.id(), threadId);
    }

    @PostMapping("/assistant/approvals/{threadId}")
    public AiApprovalResultVO resolveApproval(
            @PathVariable String threadId,
            @Valid @RequestBody AssistantApprovalDTO request) {
        return copilotService.resolveApproval(currentUser.id(), threadId, request);
    }

    @GetMapping("/seller-analyses")
    public List<AiTaskVO> listSellerAnalyses(@RequestParam long listingId,
                                             @RequestParam(defaultValue = "5") int limit) {
        ListingDO listing = listingMapper.selectById(listingId);
        if (listing == null || !listing.getSellerId().equals(currentUser.id())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权查看该商品经营分析");
        }
        return taskService.listSellerAnalyses(currentUser.id(), listingId, limit);
    }

    @PostMapping("/seller-analyses")
    public ResponseEntity<Map<String, String>> sellerAnalysis(
            @Valid @RequestBody SellerAnalysisRequestDTO request) {
        ListingDO listing = listingMapper.selectById(request.listingId());
        if (listing == null || !listing.getSellerId().equals(currentUser.id())) {
            // 经营建议可能包含价格和流量信息，入口先校验商品归属，避免分析其他卖家的商品。
            throw new BusinessException(ResultCode.FORBIDDEN, "无权分析该商品");
        }
        long id = taskService.submitSellerAnalysis(currentUser.id(), request);
        return ResponseEntity.accepted().body(Map.of("taskId", Long.toString(id)));
    }

    @GetMapping("/dispute-summaries")
    public List<AiTaskVO> listDisputeSummaries(@RequestParam long orderId,
                                               @RequestParam(defaultValue = "5") int limit) {
        OrderDO order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "订单不存在");
        }
        if (!currentUser.hasRole("ADMIN") && !order.getBuyerId().equals(currentUser.id())
                && !order.getSellerId().equals(currentUser.id())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权查看该争议");
        }
        return taskService.listDisputeSummaries(orderId, limit);
    }

    @PostMapping("/dispute-summaries")
    public ResponseEntity<Map<String, String>> disputeSummary(
            @Valid @RequestBody DisputeSummaryRequestDTO request) {
        OrderDO order = orderMapper.selectById(request.orderId());
        if (order == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "订单不存在");
        }
        if (!currentUser.hasRole("ADMIN") && !order.getBuyerId().equals(currentUser.id())
                && !order.getSellerId().equals(currentUser.id())) {
            // 争议摘要只向订单买卖双方或管理员开放，避免聊天和证据信息跨订单泄露。
            throw new BusinessException(ResultCode.FORBIDDEN, "无权查看该争议");
        }
        long id = taskService.submitDisputeSummary(currentUser.id(), request.orderId());
        return ResponseEntity.accepted().body(Map.of("taskId", Long.toString(id)));
    }
}
