package com.lotflow.vo;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * AI Copilot 持久化消息视图（含引用数组、Agent 推理轨迹与 Token 观测指标）。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
public record AiMessageVO(
        String id,
        String role,
        String content,
        String intent,
        List<Map<String, Object>> citations,
        List<Map<String, Object>> traceSteps,
        String modelName,
        Integer promptTokens,
        Integer completionTokens,
        Long latencyMs,
        boolean cacheHit,
        String traceId,
        OffsetDateTime createdAt
) {
}
