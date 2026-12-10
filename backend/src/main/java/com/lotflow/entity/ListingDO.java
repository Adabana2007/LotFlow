package com.lotflow.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.lotflow.common.JsonbStringTypeHandler;
import com.lotflow.entity.enums.DomainEnums.ListingStatus;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * 商品主聚合数据对象（审核记录独立拆表至 {@link ListingReviewDO}）。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Getter
@Setter
@TableName(value = "listing", autoResultMap = true)
public class ListingDO extends BaseDO {

    private Long sellerId;
    private String title;
    private String description;
    private String categoryCode;
    private String conditionCode;
    private String defects;

    /** 起拍价（两位小数，价格链上界）。 */
    private BigDecimal startPrice;

    /** 拍卖持续小时数（1~72）。 */
    private Integer durationHours;

    /** 计划开拍时间（UTC）。 */
    private OffsetDateTime scheduledStart;

    /** 是否授权流拍自动降级至秒杀和商城。 */
    @TableField("is_auto_downgrade")
    private Boolean autoDowngrade;

    /** 秒杀价（可选，两位小数）。 */
    private BigDecimal seckillPrice;

    /** 商城一口价（可选，两位小数）。 */
    private BigDecimal shopPrice;

    /** 商品级私信覆盖开关（null 继承卖家默认设置）。 */
    @TableField("is_chat_enabled")
    private Boolean chatEnabled;

    private ListingStatus status;
    private String rejectionReason;

    /** 有序商品图片元数据 JSON 快照。 */
    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String imagesJson;

    /** 最新一次审核记录 ID（指向 listing_review.id）。 */
    private Long currentReviewId;

    /** 联表只读：卖家对外展示昵称（非数据库列）。 */
    @TableField(exist = false)
    private String sellerDisplayName;

    /** 联表只读：卖家当前信用分（非数据库列）。 */
    @TableField(exist = false)
    private Integer sellerCreditScore;
}
