package com.lotflow.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.lotflow.entity.enums.DomainEnums.RoleCode;
import com.lotflow.entity.enums.DomainEnums.UserStatus;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * 平台用户账号及其单一业务角色数据对象。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Getter
@Setter
@TableName("app_user")
public class UserDO {

    /** 主键 ID。 */
    @TableId(type = IdType.AUTO)
    private Long id;

    private String username;
    private String phone;
    private String passwordHash;
    private String displayName;
    private RoleCode roleCode;
    private UserStatus status;

    /** 账号级私信默认开关。 */
    @TableField("is_chat_enabled")
    private Boolean chatEnabled;

    /** 累计审核通过商品数。 */
    private Integer completedReviewCount;

    /** 信用分（区间 0~120）。 */
    private Integer creditScore;

    private String avatarObjectKey;

    /** 是否接收拍卖即将结束提醒。 */
    @TableField("is_notify_auction_ending")
    private Boolean notifyAuctionEnding;

    /** 是否接收订单付款提醒。 */
    @TableField("is_notify_order_payment")
    private Boolean notifyOrderPayment;

    /** 是否接收新私信提醒。 */
    @TableField("is_notify_messages")
    private Boolean notifyMessages;

    /** 是否启用 TOTP 双因素认证。 */
    @TableField("is_two_factor_enabled")
    private Boolean twoFactorEnabled;

    private String twoFactorSecret;

    /** 创建时间（UTC）。 */
    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createTime;

    /** 更新时间（UTC）。 */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updateTime;

    /** 逻辑删除标记。 */
    @TableLogic
    @TableField("is_deleted")
    private Boolean deleted;
}
