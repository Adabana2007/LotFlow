package com.lotflow.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 关闭二次验证同时要求密码和有效动态码，避免仅凭已泄露的访问令牌降低安全等级。 */
public record TwoFactorDisableDTO(
        @NotBlank @Size(max = 72) String password,
        @NotBlank @Pattern(regexp = "^\\d{6}$", message = "动态验证码必须是六位数字") String code
) {
}
