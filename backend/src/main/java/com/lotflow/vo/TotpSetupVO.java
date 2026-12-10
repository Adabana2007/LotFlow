package com.lotflow.vo;

/** 只在初始化时返回一次的 TOTP 密钥与标准 otpauth 地址。 */
public record TotpSetupVO(String secret, String otpauthUri) {
}
