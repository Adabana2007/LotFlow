package com.lotflow.entity.enums;

/**
 * 业务状态枚举集中定义，数据库统一持久化稳定英文编码字符串。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
public final class DomainEnums {

    private DomainEnums() {
    }

    /** 账号访问状态。 */
    public enum UserStatus {
        /** 正常活跃。 */
        ACTIVE,
        /** 功能受限（禁交易/发帖）。 */
        RESTRICTED,
        /** 永久/手动禁用。 */
        DISABLED
    }

    /** 平台用户单一业务角色。 */
    public enum RoleCode {
        /** 普通用户（可买可卖）。 */
        USER,
        /** 审核专员。 */
        REVIEWER,
        /** 平台管理员。 */
        ADMIN
    }

    /** 商品全生命周期及当前在售渠道状态。 */
    public enum ListingStatus {
        /** 草稿未提审。 */
        DRAFT,
        /** 审核中。 */
        PENDING_REVIEW,
        /** 审核通过待排期。 */
        APPROVED,
        /** 审核退回待修改。 */
        CHANGES_REQUIRED,
        /** 审核驳回。 */
        REJECTED,
        /** 已排期待开拍。 */
        SCHEDULED,
        /** 拍卖进行中。 */
        AUCTION_LIVE,
        /** 已成交待买家付款。 */
        SOLD_PENDING_PAYMENT,
        /** 订单履约中。 */
        ORDER_FULFILLING,
        /** 交易已完成。 */
        COMPLETED,
        /** 售后争议中。 */
        DISPUTED,
        /** 拍卖流拍。 */
        UNSOLD,
        /** 流拍待卖家决策。 */
        WAITING_SELLER_DECISION,
        /** 限时秒杀中。 */
        SECKILL,
        /** 商城一口价在售。 */
        SHOP,
        /** 已退回卖家库存。 */
        RETURNED,
        /** 已取消。 */
        CANCELLED
    }

    /** 商品终审结论。 */
    public enum ReviewDecisionValue {
        /** 审核通过。 */
        APPROVED,
        /** 审核驳回。 */
        REJECTED,
        /** 退回补充修改。 */
        CHANGES_REQUIRED
    }

    /** 审核结论来源。 */
    public enum ReviewDecisionSource {
        /** 人工终审。 */
        HUMAN,
        /** 平台确定性低风险策略。 */
        SYSTEM_POLICY
    }

    /** 商品审核流水阶段状态。 */
    public enum ReviewStatus {
        /** 等待 AI 风险初筛。 */
        PENDING_AI,
        /** AI 初筛完成，等待人工终审。 */
        MANUAL_PENDING,
        /** 人工终审通过。 */
        APPROVED_BY_HUMAN,
        /** 平台策略自动通过。 */
        APPROVED_BY_SYSTEM_POLICY,
        /** 要求卖家修改重提。 */
        CHANGES_REQUIRED,
        /** 审核拒绝。 */
        REJECTED
    }

    /** AI 风险初筛等级（仅作建议参考）。 */
    public enum RiskLevel {
        /** 低风险。 */
        LOW,
        /** 中风险。 */
        MEDIUM,
        /** 高风险。 */
        HIGH
    }

    /** 拍卖场次状态。 */
    public enum AuctionStatus {
        /** 已排期待开拍。 */
        SCHEDULED,
        /** 竞拍进行中。 */
        LIVE,
        /** 已截拍成交。 */
        ENDED,
        /** 无有效出价流拍。 */
        UNSOLD,
        /** 卖家取消。 */
        CANCELLED
    }

    /** 出价记录状态。 */
    public enum BidStatus {
        /** 有效出价。 */
        VALID,
        /** 已取消。 */
        CANCELLED
    }

    /** 保证金角色类型。 */
    public enum DepositType {
        /** 买家竞拍保证金。 */
        BUYER,
        /** 卖家履约保证金。 */
        SELLER
    }

    /** 保证金生命周期状态。 */
    public enum DepositStatus {
        /** 冻结持有中。 */
        HELD,
        /** 已原路解冻。 */
        RELEASED,
        /** 已抵扣成交货款。 */
        CONSUMED,
        /** 已违约赔付对方。 */
        COMPENSATED
    }

    /** 交易订单状态机。 */
    public enum OrderStatus {
        /** 待买家付款。 */
        PENDING_PAYMENT,
        /** 已付款进入平台担保。 */
        PAID,
        /** 卖家已发货。 */
        SHIPPED,
        /** 买家已收货（进入 7 天争议窗口）。 */
        RECEIVED,
        /** 买家发起争议处理中。 */
        DISPUTED,
        /** 争议期结束，货款结算完成。 */
        COMPLETED,
        /** 买家超时未付款违约。 */
        BUYER_DEFAULTED,
        /** 订单已取消。 */
        CANCELLED,
        /** 第二高出价顺延要约待接受付款。 */
        SECOND_CHANCE
    }

    /** 商品销售渠道类型。 */
    public enum SaleChannelType {
        /** 拍卖。 */
        AUCTION,
        /** 限时秒杀。 */
        SECKILL,
        /** 商城一口价。 */
        SHOP
    }

    /** 销售渠道状态。 */
    public enum SaleChannelStatus {
        /** 已排期未生效。 */
        SCHEDULED,
        /** 在售中。 */
        ACTIVE,
        /** 已售出。 */
        SOLD,
        /** 未售出结束。 */
        UNSOLD,
        /** 已取消。 */
        CANCELLED
    }

    /** 流拍决策窗口状态。 */
    public enum ChannelDecisionStatus {
        /** 等待卖家选择。 */
        WAITING,
        /** 卖家已完成决策。 */
        DECIDED,
        /** 超时未选由系统回收。 */
        EXPIRED
    }

    /** 卖家流拍处置选择。 */
    public enum ChannelDecisionValue {
        /** 重新发起拍卖。 */
        REAUCTION,
        /** 降级进入秒杀。 */
        SECKILL,
        /** 退回库存。 */
        RETURN_INVENTORY
    }

    /** 秒杀预占记录状态。 */
    public enum ReservationStatus {
        /** 已预占锁单等待付款。 */
        RESERVED,
        /** 已支付成单。 */
        ORDERED,
        /** 超时释放过期。 */
        EXPIRED
    }

    /** 私信会话状态。 */
    public enum ConversationStatus {
        /** 正常对话中。 */
        OPEN,
        /** 已关闭。 */
        CLOSED
    }

    /** AI 异步任务状态。 */
    public enum AiTaskStatus {
        /** 排队中。 */
        QUEUED,
        /** 执行中。 */
        RUNNING,
        /** 执行成功。 */
        SUCCEEDED,
        /** 执行失败。 */
        FAILED,
        /** 已降级收敛。 */
        FALLBACK
    }

    /** 订单售后争议状态。 */
    public enum DisputeStatus {
        /** 处理中。 */
        OPEN,
        /** 已裁决结案。 */
        RESOLVED
    }

    /** 运营争议裁决方向。 */
    public enum DisputeResolutionValue {
        /** 买家胜诉退款。 */
        BUYER_WINS,
        /** 卖家胜诉放款。 */
        SELLER_WINS,
        /** 买家撤回争议。 */
        BUYER_WITHDRAWS
    }

    /** AI Copilot 消息角色。 */
    public enum AiMessageRole {
        /** 用户提问。 */
        USER,
        /** 助手回复。 */
        ASSISTANT
    }

    /** AI Copilot HITL 写操作类型。 */
    public enum AiApprovalActionType {
        /** 商品改价。 */
        PRICE_CHANGE,
        /** 商品下架。 */
        TAKEDOWN
    }

    /** AI Copilot HITL 审批执行状态。 */
    public enum AiApprovalStatus {
        /** 待用户确认。 */
        PENDING,
        /** 用户已批准，等待执行。 */
        APPROVED,
        /** 用户已拒绝。 */
        REJECTED,
        /** 业务事务已执行成功。 */
        EXECUTED,
        /** 业务校验或执行失败。 */
        FAILED
    }
}
