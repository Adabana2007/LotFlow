package com.lotflow.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** 一次六位 TOTP 动态验证码。 */
public record TwoFactorCodeDTO(
        @NotBlank @Pattern(regexp = "^\\d{6}$", message = "动态验证码必须是六位数字") String code
) {
}
