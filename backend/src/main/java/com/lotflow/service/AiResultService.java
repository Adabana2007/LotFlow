package com.lotflow.service;

import com.lotflow.ai.AiCallMeta;
import com.lotflow.ai.chat.ChatRiskAiResult;

/** AI 调用结果持久化。 */
public interface AiResultService {

    void markRunning(long taskId);

    void completeListingDraft(long taskId, Object output, AiCallMeta call,
                              String promptVersion);

    void completeReview(long taskId, long listingId, long reviewGeneration, Object output,
                        AiCallMeta call, String promptVersion,
                        boolean policyAutoApprovalEligible);

    void completeChatRisk(long taskId, long messageId, ChatRiskAiResult output,
                          AiCallMeta call, String promptVersion);

    void completeGeneric(long taskId, Object output, AiCallMeta call,
                         String promptVersion);

    void fail(long taskId, String errorCode);
}
