package com.lotflow.controller;

import com.lotflow.ai.AiServiceProperties;
import com.lotflow.common.BusinessException;
import com.lotflow.common.ResultCode;
import com.lotflow.entity.WalletAccountDO;
import com.lotflow.service.ListingService;
import com.lotflow.service.OrderService;
import com.lotflow.service.WalletService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;

/** 仅供 Python AI 服务调用的只读接口，用户身份由服务端传入而不是模型决定。 */
@RestController
@RequestMapping("/internal/ai")
@RequiredArgsConstructor
public class InternalAiController {

    private final AiServiceProperties properties;
    private final ListingService listingService;
    private final OrderService orderService;
    private final WalletService walletService;

    @GetMapping("/my-listings")
    public List<Map<String, String>> myListings(
            @RequestHeader(value = "X-Internal-Token", required = false) String token,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        long uid = requireInternal(token, userId);
        return listingService.listMine(uid).stream().map(item -> Map.of(
                "id", item.id(), "title", item.title(), "status", item.status())).toList();
    }

    @GetMapping("/my-orders")
    public List<Map<String, String>> myOrders(
            @RequestHeader(value = "X-Internal-Token", required = false) String token,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        long uid = requireInternal(token, userId);
        return orderService.listMine(uid).stream().map(item -> Map.of(
                "id", item.id(), "orderNo", item.orderNo(), "status", item.status())).toList();
    }

    @GetMapping("/my-wallet")
    public Map<String, String> myWallet(
            @RequestHeader(value = "X-Internal-Token", required = false) String token,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        long uid = requireInternal(token, userId);
        WalletAccountDO wallet = walletService.getWallet(uid);
        return Map.of("available", wallet.getAvailableBalance().toPlainString(),
                "frozen", wallet.getFrozenBalance().toPlainString());
    }

    private long requireInternal(String token, Long userId) {
        byte[] expected = properties.internalToken().getBytes(StandardCharsets.UTF_8);
        byte[] actual = token == null ? new byte[0] : token.getBytes(StandardCharsets.UTF_8);
        // 固定时间比较，避免通过响应时间猜内部凭证。
        if (!MessageDigest.isEqual(expected, actual)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "内部凭证无效");
        }
        if (userId == null) {
            throw new BusinessException(ResultCode.FORBIDDEN, "缺少用户身份");
        }
        return userId;
    }
}
