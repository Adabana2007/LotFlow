package com.lotflow.service;

import com.lotflow.dto.ListingDraftRequestDTO;
import com.lotflow.dto.SellerAnalysisRequestDTO;
import com.lotflow.vo.AiTaskVO;

import java.util.List;

/** AI 任务创建和异步投递。 */
public interface AiTaskService {

    long submitListingDraft(long userId, ListingDraftRequestDTO request);

    long createReviewTask(long listingId, long reviewGeneration);

    long createChatRiskTask(long messageId);

    long submitSellerAnalysis(long userId, SellerAnalysisRequestDTO request);

    long submitDisputeSummary(long userId, long orderId);

    AiTaskVO get(long userId, boolean privileged, long taskId);

    /** 查询某商品已持久化的卖家 AI 经营建议历史记录。 */
    List<AiTaskVO> listSellerAnalyses(long userId, long listingId, int limit);

    /** 查询某订单已持久化的争议 AI 摘要历史记录。 */
    List<AiTaskVO> listDisputeSummaries(long orderId, int limit);
}
