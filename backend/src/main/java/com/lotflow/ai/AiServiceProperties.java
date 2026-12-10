package com.lotflow.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** Python AI 服务的连接配置。密钥与 prompt 全部在对方服务，这里只有地址和内部凭证。 */
@ConfigurationProperties("lotflow.ai.service")
public record AiServiceProperties(
        String baseUrl,
        String internalToken,
        Duration connectTimeout,
        Duration readTimeout,
        String promptVersion
) {
    public AiServiceProperties {
        baseUrl = baseUrl == null || baseUrl.isBlank() ? "http://localhost:8000" : baseUrl;
        internalToken = internalToken == null ? "" : internalToken;
        connectTimeout = connectTimeout == null ? Duration.ofSeconds(2) : connectTimeout;
        readTimeout = readTimeout == null ? Duration.ofSeconds(60) : readTimeout;
        promptVersion = promptVersion == null ? "v1" : promptVersion;
    }

    public boolean enabled() {
        return baseUrl != null && !baseUrl.isBlank();
    }
}
