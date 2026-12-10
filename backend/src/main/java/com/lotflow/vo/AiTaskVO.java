package com.lotflow.vo;

import com.lotflow.entity.AiTaskDO;

import java.time.OffsetDateTime;

/**
 * AI 异步任务状态、Token 消耗与链路追踪摘要视图。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
public record AiTaskVO(
        String id,
        String taskType,
        String status,
        String outputSummary,
        String modelName,
        String promptVersion,
        Integer promptTokens,
        Integer completionTokens,
        Long latencyMs,
        String traceId,
        String errorCode,
        OffsetDateTime createdAt
) {
    public static AiTaskVO from(AiTaskDO task) {
        return new AiTaskVO(task.getId().toString(), task.getTaskType(), task.getStatus().name(),
                task.getOutputSummary(), task.getModelName(), task.getPromptVersion(),
                task.getPromptTokens(), task.getCompletionTokens(), task.getLatencyMs(),
                task.getTraceId(), task.getErrorCode(), task.getCreateTime());
    }
}
