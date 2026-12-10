package com.lotflow.config;

import com.lotflow.entity.UserDO;
import com.lotflow.entity.enums.DomainEnums.RoleCode;
import com.lotflow.entity.enums.DomainEnums.UserStatus;
import com.lotflow.mapper.UserMapper;
import com.lotflow.service.WalletService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 部署环境管理员账号幂等初始化组件。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdminBootstrap {

    private final AdminProperties properties;
    private final UserMapper userMapper;
    private final WalletService walletService;
    private final PasswordEncoder passwordEncoder;

    @EventListener(ApplicationReadyEvent.class)
    @Transactional(rollbackFor = Exception.class)
    public void initialize() {
        // 管理员只能通过部署环境变量初始化；缺少手机号或密码时保持无管理员状态，不开放公开注册入口。
        if (properties.phone() == null || properties.phone().isBlank()
                || properties.password() == null || properties.password().isBlank()) {
            return;
        }
        // Windows 命令行传参易混入首尾空白，显式 trim 避免生成不可预测的 BCrypt 摘要导致登录 401。
        String phone = properties.phone().trim();
        String password = properties.password().trim();
        String nickname = properties.nickname() == null || properties.nickname().isBlank()
                ? "LotFlow Admin" : properties.nickname().trim();

        UserDO user = userMapper.selectByPhone(phone);
        if (user == null) {
            user = new UserDO();
            user.setUsername(phone);
            user.setPhone(phone);
            user.setDisplayName(nickname);
            user.setPasswordHash(passwordEncoder.encode(password));
            user.setRoleCode(RoleCode.ADMIN);
            user.setStatus(UserStatus.ACTIVE);
            user.setChatEnabled(false);
            user.setCompletedReviewCount(0);
            user.setCreditScore(100);
            user.setNotifyAuctionEnding(true);
            user.setNotifyOrderPayment(true);
            user.setNotifyMessages(true);
            user.setTwoFactorEnabled(false);
            userMapper.insert(user);
            // 管理员账号和平台钱包必须同事务创建，保障后台调试资金路径可用。
            walletService.createUserAccount(user.getId());
            log.info("admin bootstrap created account, phone={}, passwordLength={}",
                    maskPhone(phone), password.length());
            return;
        }
        if (user.getRoleCode() != RoleCode.ADMIN) {
            // 手机号已被普通用户注册时拒绝启动，避免环境变量把既有账号静默提升为管理员。
            throw new IllegalStateException(
                    "ADMIN_PHONE belongs to an existing non-admin account");
        }
        // 部署环境变量显式变更管理员密码时同步更新哈希，避免老库旧哈希导致环境变量登录 401。
        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            user.setPasswordHash(passwordEncoder.encode(password));
            user.setDisplayName(nickname);
            userMapper.updateById(user);
            log.info("admin bootstrap synced password, phone={}, passwordLength={}",
                    maskPhone(phone), password.length());
        }
    }

    private String maskPhone(String phone) {
        if (phone.length() <= 4) {
            return "****";
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 2);
    }
}
