package com.lotflow.ai;

import com.lotflow.common.BusinessException;
import com.lotflow.common.ResultCode;
import com.lotflow.dto.KnowledgeDebugSearchDTO;
import com.lotflow.dto.KnowledgeDocumentUploadDTO;
import com.lotflow.vo.KnowledgeIndexVO;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Python AI 服务 HTTP 与 SSE 流式客户端。
 * 注入 Spring Boot 自动装配的 {@link RestClient.Builder} 与 {@link WebClient.Builder}，
 * 确保跨线程场景下 W3C {@code traceparent} 链路头持续透传。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Slf4j
@Component
public class AiClient {

    private static final ParameterizedTypeReference<ServerSentEvent<String>> SSE_TYPE =
            new ParameterizedTypeReference<>() {
            };

    private final AiServiceProperties properties;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;
    private final WebClient webClient;

    public AiClient(AiServiceProperties properties, ObjectMapper objectMapper,
                    RestClient.Builder restClientBuilder, WebClient.Builder webClientBuilder) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) properties.connectTimeout().toMillis());
        factory.setReadTimeout((int) properties.readTimeout().toMillis());
        // 必须基于 Spring 注入的 Builder 克隆构建，否则会绕过链路追踪与指标拦截器。
        this.restClient = restClientBuilder.clone()
                .baseUrl(properties.baseUrl())
                .requestFactory(factory)
                .build();
        this.webClient = webClientBuilder.clone()
                .baseUrl(properties.baseUrl())
                .build();
    }

    public <T> AiCall<T> task(String capability, long taskId, Object input, Class<T> type) {
        requireEnabled();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("taskId", taskId);
        body.put("input", input);
        // 结构化任务不涉及用户数据访问，meta 只带版本，身份只用于日志。
        body.put("meta", Map.of("promptVersion", properties.promptVersion()));
        return parse(postJson("/v1/ai/tasks/" + capability, body), type);
    }

    public AssistantAnswer assistant(long userId, String question) {
        requireEnabled();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("input", Map.of("question", question));
        body.put("meta", Map.of("userId", userId, "promptVersion", properties.promptVersion()));
        JsonNode root = read(postJson("/v1/ai/assistant", body));
        JsonNode data = root.path("data");
        List<String> citations = new ArrayList<>();
        data.path("citations").forEach(item -> citations.add(item.asString("")));
        return new AssistantAnswer(data.path("answer").asString(""), List.copyOf(citations));
    }

    /**
     * 订阅 Python AI 服务的标准化 SSE 事件流，并在调用线程提前捕获 W3C traceparent 头透传至 Reactor 线程。
     *
     * @param userId 当前登录用户 ID
     * @param question 用户提问正文
     * @param threadId 多轮对话线程 ID
     * @return 上游 SSE 事件流
     */
    public Flux<ServerSentEvent<String>> streamAssistant(long userId, String question, String threadId) {
        requireEnabled();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("userId", userId);
        body.put("question", question);
        body.put("threadId", threadId);

        String traceparent = buildTraceparentFromMdc();
        log.info("streaming ai assistant POST /v1/ai/assistant/stream, threadId={}", threadId);
        WebClient.RequestBodySpec spec = webClient.post()
                .uri("/v1/ai/assistant/stream")
                .header("X-Internal-Token", properties.internalToken())
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM);
        if (traceparent != null) {
            spec = spec.header("traceparent", traceparent);
        }
        return spec.bodyValue(body)
                .retrieve()
                .bodyToFlux(SSE_TYPE);
    }

    /**
     * 业务事务提交后回调 Python LangGraph 执行 {@code Command(resume=...)} 收尾挂起状态。
     *
     * @param threadId 线程 ID
     * @param approved 是否批准执行
     */
    public void resumeApproval(String threadId, boolean approved) {
        requireEnabled();
        postJson("/v1/ai/assistant/approvals/" + threadId, Map.of("approved", approved));
    }

    public KnowledgeIndexVO knowledgeStatus() {
        requireEnabled();
        JsonNode root = read(get("/v1/ai/admin/knowledge/status"));
        return new KnowledgeIndexVO(root.path("ready").asBoolean(false),
                textOrNull(root, "activeVersion"), textOrNull(root, "lastError"));
    }

    public void rebuildKnowledge(boolean force) {
        requireEnabled();
        postWithoutBody("/v1/ai/admin/knowledge/rebuild?force=" + force);
    }

    public JsonNode debugKnowledgeSearch(KnowledgeDebugSearchDTO request) {
        requireEnabled();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("query", request.query());
        if (request.topK() != null) {
            body.put("topK", request.topK());
        }
        if (request.documentType() != null && !request.documentType().isBlank()) {
            body.put("documentType", request.documentType().trim());
        }
        return read(postJson("/v1/ai/admin/knowledge/debug-search", body));
    }

    public JsonNode listKnowledgeDocuments() {
        requireEnabled();
        return read(get("/v1/ai/admin/knowledge/documents"));
    }

    public JsonNode uploadKnowledgeDocument(KnowledgeDocumentUploadDTO request) {
        requireEnabled();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("filename", request.filename());
        body.put("content", request.content());
        body.put("documentType",
                request.documentType() == null || request.documentType().isBlank()
                        ? "PLATFORM_RULE" : request.documentType().trim());
        body.put("triggerRebuild", request.triggerRebuild() == null || request.triggerRebuild());
        return read(postJson("/v1/ai/admin/knowledge/documents", body));
    }

    private String postJson(String path, Object body) {
        log.info("calling ai service POST {}", path);
        try {
            return restClient.post().uri(path)
                    .header("X-Internal-Token", properties.internalToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException exception) {
            // 上游 4xx/5xx 一律视为 AI 不可用，由调用方决定降级或重试。
            throw new BusinessException(ResultCode.AI_UNAVAILABLE, "AI 服务调用失败", exception);
        } catch (ResourceAccessException exception) {
            throw new BusinessException(ResultCode.AI_UNAVAILABLE, "AI 服务不可达", exception);
        }
    }

    private String postWithoutBody(String path) {
        log.info("calling ai service POST {} (no body)", path);
        try {
            return restClient.post().uri(path)
                    .header("X-Internal-Token", properties.internalToken())
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException exception) {
            throw new BusinessException(ResultCode.AI_UNAVAILABLE, "AI 服务调用失败", exception);
        } catch (ResourceAccessException exception) {
            throw new BusinessException(ResultCode.AI_UNAVAILABLE, "AI 服务不可达", exception);
        }
    }

    private String get(String path) {
        log.info("calling ai service GET {}", path);
        try {
            return restClient.get().uri(path)
                    .header("X-Internal-Token", properties.internalToken())
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException | ResourceAccessException exception) {
            throw new BusinessException(ResultCode.AI_UNAVAILABLE, "AI 服务不可达", exception);
        }
    }

    private <T> AiCall<T> parse(String raw, Class<T> type) {
        try {
            JsonNode root = objectMapper.readTree(raw);
            T data = objectMapper.treeToValue(root.path("data"), type);
            AiCallMeta meta = objectMapper.treeToValue(root.path("meta"), AiCallMeta.class);
            return new AiCall<>(data, meta);
        } catch (JacksonException exception) {
            throw new BusinessException(ResultCode.AI_UNAVAILABLE, "AI 结果解析失败", exception);
        }
    }

    private JsonNode read(String raw) {
        try {
            return objectMapper.readTree(raw);
        } catch (JacksonException exception) {
            throw new BusinessException(ResultCode.AI_UNAVAILABLE, "AI 结果解析失败", exception);
        }
    }

    private String textOrNull(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asString(null);
    }

    private String buildTraceparentFromMdc() {
        String traceId = MDC.get("traceId");
        String spanId = MDC.get("spanId");
        if (traceId == null || traceId.length() != 32 || spanId == null || spanId.length() != 16) {
            return null;
        }
        return "00-" + traceId + "-" + spanId + "-01";
    }

    private void requireEnabled() {
        if (!properties.enabled()) {
            throw new BusinessException(ResultCode.AI_UNAVAILABLE, "AI 服务未配置");
        }
    }

    public record AiCall<T>(T data, AiCallMeta meta) {
    }

    public record AssistantAnswer(String answer, List<String> citations) {
    }
}
