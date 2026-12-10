package com.lotflow.ai;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** 一次 AI 调用的元数据，用于任务审计与成本统计。 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AiCallMeta(String model, Integer promptTokens, Integer completionTokens,
                         long latencyMs, String promptVersion, String traceId,
                         Boolean cacheHit) {
}
