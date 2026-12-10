package com.lotflow.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** 与 JWT 轮换解耦的认证敏感数据加密配置。 */
@ConfigurationProperties("lotflow.auth-crypto")
public record AuthCryptoProperties(String totpEncryptionSecret) {
}
