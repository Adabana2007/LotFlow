package com.lotflow.service;

import com.lotflow.entity.UserDO;
import com.lotflow.vo.TotpSetupVO;

/** TOTP 二次验证的密钥初始化、登录校验和关闭确认。 */
public interface TwoFactorService {

    TotpSetupVO beginSetup(long userId);

    void confirmSetup(long userId, String code);

    void disable(long userId, String password, String code);

    void verifyLogin(UserDO user, String code);
}
