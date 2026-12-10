-- ============================================================================
-- LotFlow 平台初始化表结构（Flyway V1）
-- 遵循《阿里巴巴 Java 开发手册（黄山版）》数据库规约与 PostgreSQL 18 最佳实践：
--   1. 单数表名、全小写下划线、禁用外键与级联、全部逻辑删除（审计/流水表除外）
--   2. 必备三字段：id、create_time、update_time（UTC timestamptz）
--   3. 布尔列统一 is_xxx，索引命名统一 pk_/uk_/idx_，超长文本使用 text
--   4. 金额统一 numeric(18, 2)，业务唯一性与时态约束由唯一索引兜底
-- ============================================================================

-- ----------------------------------------------------------------------------
-- 1. 用户与权限域
-- ----------------------------------------------------------------------------
create table app_user (
    id                       bigint generated always as identity,
    username                 varchar(64)  not null,
    phone                    varchar(32)  not null,
    password_hash            varchar(100) not null,
    display_name             varchar(80)  not null,
    role_code                varchar(16)  not null default 'USER',
    status                   varchar(16)  not null default 'ACTIVE',
    is_chat_enabled          boolean      not null default false,
    completed_review_count   integer      not null default 0,
    credit_score             integer      not null default 100,
    avatar_object_key        varchar(512),
    is_notify_auction_ending boolean      not null default true,
    is_notify_order_payment  boolean      not null default true,
    is_notify_messages       boolean      not null default true,
    is_two_factor_enabled    boolean      not null default false,
    two_factor_secret        varchar(512),
    create_time              timestamptz  not null default current_timestamp,
    update_time              timestamptz  not null default current_timestamp,
    is_deleted               boolean      not null default false,
    constraint pk_app_user primary key (id),
    constraint uk_app_user_username unique (username),
    constraint uk_app_user_phone unique (phone),
    constraint ck_app_user_role check (role_code in ('USER', 'REVIEWER', 'ADMIN')),
    constraint ck_app_user_status check (status in ('ACTIVE', 'RESTRICTED', 'DISABLED')),
    constraint ck_app_user_review_count check (completed_review_count >= 0),
    constraint ck_app_user_credit check (credit_score between 0 and 120),
    constraint ck_app_user_two_factor check (
        not is_two_factor_enabled or two_factor_secret is not null)
);

comment on table app_user is '平台用户账号及单一业务角色表';
comment on column app_user.id is '用户主键 ID';
comment on column app_user.username is '唯一登录用户名';
comment on column app_user.phone is '唯一手机号（支持手机号或用户名登录）';
comment on column app_user.password_hash is 'BCrypt 密码哈希，绝不存储明文';
comment on column app_user.display_name is '对外展示昵称';
comment on column app_user.role_code is '业务角色：USER / REVIEWER / ADMIN';
comment on column app_user.status is '账号状态：ACTIVE / RESTRICTED / DISABLED';
comment on column app_user.is_chat_enabled is '账号级私信默认开关（商品未覆盖时生效）';
comment on column app_user.completed_review_count is '累计审核通过商品数（用于新卖家前三件强制人工审核策略）';
comment on column app_user.credit_score is '信用分（区间 0~120，变更必须写审计日志）';
comment on column app_user.avatar_object_key is '用户头像相对对象键';
comment on column app_user.is_notify_auction_ending is '是否接收拍卖即将结束提醒';
comment on column app_user.is_notify_order_payment is '是否接收订单付款提醒';
comment on column app_user.is_notify_messages is '是否接收新私信提醒';
comment on column app_user.is_two_factor_enabled is '是否启用 TOTP 双因素认证';
comment on column app_user.two_factor_secret is 'AES-GCM 加密后的 TOTP 密钥种子';
comment on column app_user.create_time is '创建时间（UTC）';
comment on column app_user.update_time is '更新时间（UTC）';
comment on column app_user.is_deleted is '逻辑删除标记';

-- ----------------------------------------------------------------------------
-- 2. 商品与审核域（拆分为商品主表 listing + 独立审核历史表 listing_review）
-- ----------------------------------------------------------------------------
create sequence listing_image_id_seq start with 1 increment by 1;

create table listing (
    id                bigint generated always as identity,
    seller_id         bigint         not null,
    title             varchar(160)   not null,
    description       text           not null,
    category_code     varchar(64)    not null,
    condition_code    varchar(32)    not null,
    defects           varchar(2000),
    start_price       numeric(18, 2) not null,
    duration_hours    integer        not null,
    scheduled_start   timestamptz    not null,
    is_auto_downgrade boolean        not null default false,
    seckill_price     numeric(18, 2),
    shop_price        numeric(18, 2),
    is_chat_enabled   boolean,
    status            varchar(40)    not null default 'DRAFT',
    rejection_reason  varchar(2000),
    images_json       jsonb          not null default '[]'::jsonb,
    current_review_id bigint,
    create_time       timestamptz    not null default current_timestamp,
    update_time       timestamptz    not null default current_timestamp,
    is_deleted        boolean        not null default false,
    version           bigint         not null default 0,
    constraint pk_listing primary key (id),
    constraint ck_listing_title check (length(btrim(title)) > 0),
    constraint ck_listing_description check (char_length(description) <= 5000),
    constraint ck_listing_category check (category_code in (
        'PHONE_PC', 'DIGITAL_AUDIO', 'TOYS_CARDS', 'FASHION_BAG',
        'WATCH_JEWELRY', 'HOME_APPLIANCE', 'SPORTS_MUSIC', 'ART_COLLECTIBLE', 'OTHER')),
    constraint ck_listing_condition check (condition_code in (
        'NEW', 'LIKE_NEW', 'GOOD', 'FAIR', 'POOR', 'FOR_PARTS')),
    constraint ck_listing_duration check (duration_hours between 1 and 72),
    constraint ck_listing_price_chain check (
        start_price > 0
        and (seckill_price is null or (seckill_price > 0 and seckill_price <= start_price))
        and (shop_price is null or (shop_price > 0
             and shop_price <= coalesce(seckill_price, start_price)))),
    constraint ck_listing_images_array check (jsonb_typeof(images_json) = 'array'),
    constraint ck_listing_status check (status in (
        'DRAFT', 'PENDING_REVIEW', 'APPROVED', 'CHANGES_REQUIRED', 'REJECTED',
        'SCHEDULED', 'AUCTION_LIVE', 'SOLD_PENDING_PAYMENT', 'ORDER_FULFILLING',
        'COMPLETED', 'DISPUTED', 'UNSOLD', 'WAITING_SELLER_DECISION',
        'SECKILL', 'SHOP', 'RETURNED', 'CANCELLED'))
);

create index idx_listing_seller_status on listing (seller_id, status, id desc)
    where is_deleted = false;
create index idx_listing_public_status on listing (status, id desc)
    where is_deleted = false and status in ('SCHEDULED', 'AUCTION_LIVE', 'SECKILL', 'SHOP');
create index idx_listing_review_queue on listing (id desc)
    where is_deleted = false and status = 'PENDING_REVIEW';

comment on table listing is '商品主聚合表（精简核心属性、价格链与当前生命周期状态）';
comment on column listing.id is '商品主键 ID';
comment on column listing.seller_id is '卖家用户 ID';
comment on column listing.title is '商品标题';
comment on column listing.description is '商品详细描述（最长 5000 字符）';
comment on column listing.category_code is '商品类目编码';
comment on column listing.condition_code is '商品成色编码';
comment on column listing.defects is '卖家披露的外观或功能瑕疵';
comment on column listing.start_price is '起拍价（价格链上界）';
comment on column listing.duration_hours is '拍卖持续小时数（1~72）';
comment on column listing.scheduled_start is '计划开拍时间（UTC）';
comment on column listing.is_auto_downgrade is '是否授权流拍后自动降级至秒杀和商城';
comment on column listing.seckill_price is '秒杀价（不高于起拍价）';
comment on column listing.shop_price is '商城一口价（不高于秒杀价与起拍价）';
comment on column listing.is_chat_enabled is '商品级私信覆盖开关（NULL 继承卖家默认）';
comment on column listing.status is '商品生命周期及当前在售渠道状态';
comment on column listing.rejection_reason is '最近一次审核驳回或要求修改原因';
comment on column listing.images_json is '有序商品图片元数据快照（JSON 数组）';
comment on column listing.current_review_id is '当前最新一次提审记录 ID（关联 listing_review.id）';
comment on column listing.create_time is '创建时间（UTC）';
comment on column listing.update_time is '更新时间（UTC）';
comment on column listing.is_deleted is '逻辑删除标记';
comment on column listing.version is '乐观锁版本号';

create table listing_review (
    id                 bigint generated always as identity,
    listing_id         bigint      not null,
    seller_id          bigint      not null,
    generation_no      bigint      not null,
    review_status      varchar(40) not null default 'PENDING_AI',
    risk_level         varchar(16),
    review_evidence    text,
    is_manual_required boolean     not null default true,
    decision           varchar(32),
    decision_source    varchar(32),
    reviewer_id        bigint,
    reviewed_at        timestamptz,
    rejection_reason   varchar(2000),
    create_time        timestamptz not null default current_timestamp,
    update_time        timestamptz not null default current_timestamp,
    is_deleted         boolean     not null default false,
    version            bigint      not null default 0,
    constraint pk_listing_review primary key (id),
    constraint uk_listing_review_listing_gen unique (listing_id, generation_no),
    constraint ck_listing_review_gen check (generation_no > 0),
    constraint ck_listing_review_status check (review_status in (
        'PENDING_AI', 'MANUAL_PENDING', 'APPROVED_BY_HUMAN',
        'APPROVED_BY_SYSTEM_POLICY', 'CHANGES_REQUIRED', 'REJECTED')),
    constraint ck_listing_review_risk check (risk_level is null or risk_level in ('LOW', 'MEDIUM', 'HIGH')),
    constraint ck_listing_review_decision check (
        decision is null or decision in ('APPROVED', 'REJECTED', 'CHANGES_REQUIRED')),
    constraint ck_listing_review_source check (
        decision_source is null or decision_source in ('HUMAN', 'SYSTEM_POLICY'))
);

create index idx_listing_review_listing on listing_review (listing_id, generation_no desc)
    where is_deleted = false;
create index idx_listing_review_pending on listing_review (id desc)
    where is_deleted = false and review_status in ('PENDING_AI', 'MANUAL_PENDING');

comment on table listing_review is '商品审核历史记录表（每次重提独立成行，完整保留 AI 证据与终审轨迹）';
comment on column listing_review.id is '审核记录主键 ID';
comment on column listing_review.listing_id is '关联商品 ID';
comment on column listing_review.seller_id is '卖家用户 ID';
comment on column listing_review.generation_no is '同商品提审代数（从 1 递增，用于防 AI 乱序回调覆盖）';
comment on column listing_review.review_status is '审核阶段状态';
comment on column listing_review.risk_level is 'AI 初筛风险等级建议（非最终结论）';
comment on column listing_review.review_evidence is 'AI 命中规则与风险证据详情';
comment on column listing_review.is_manual_required is '平台策略是否强制人工终审';
comment on column listing_review.decision is '最终审核结论：APPROVED / REJECTED / CHANGES_REQUIRED';
comment on column listing_review.decision_source is '结论来源：HUMAN / SYSTEM_POLICY';
comment on column listing_review.reviewer_id is '人工终审员用户 ID';
comment on column listing_review.reviewed_at is '终审完成时间（UTC）';
comment on column listing_review.rejection_reason is '驳回或退回修改说明';
comment on column listing_review.create_time is '创建时间（UTC）';
comment on column listing_review.update_time is '更新时间（UTC）';
comment on column listing_review.is_deleted is '逻辑删除标记';
comment on column listing_review.version is '乐观锁版本号';

-- ----------------------------------------------------------------------------
-- 3. 拍卖、出价与保证金域
-- ----------------------------------------------------------------------------
create table auction (
    id                bigint generated always as identity,
    listing_id        bigint         not null,
    seller_id         bigint         not null,
    attempt_no        integer        not null,
    start_price       numeric(18, 2) not null,
    current_price     numeric(18, 2) not null,
    bid_count         integer        not null default 0,
    status            varchar(20)    not null default 'SCHEDULED',
    start_time        timestamptz    not null,
    end_time          timestamptz    not null,
    extension_seconds integer        not null default 0,
    highest_bidder_id bigint,
    highest_bid_id    bigint,
    create_time       timestamptz    not null default current_timestamp,
    update_time       timestamptz    not null default current_timestamp,
    is_deleted        boolean        not null default false,
    version           bigint         not null default 0,
    constraint pk_auction primary key (id),
    constraint uk_auction_listing_attempt unique (listing_id, attempt_no),
    constraint ck_auction_attempt check (attempt_no > 0),
    constraint ck_auction_price check (start_price > 0 and current_price >= start_price),
    constraint ck_auction_bid_count check (bid_count >= 0),
    constraint ck_auction_time check (end_time > start_time),
    constraint ck_auction_status check (status in ('SCHEDULED', 'LIVE', 'ENDED', 'UNSOLD', 'CANCELLED')),
    constraint ck_auction_extension check (extension_seconds >= 0)
);

create index idx_auction_due on auction (status, start_time, end_time)
    where is_deleted = false and status in ('SCHEDULED', 'LIVE');
create index idx_auction_listing on auction (listing_id, id desc)
    where is_deleted = false;

comment on table auction is '单件商品拍卖场次与并发控制聚合表';
comment on column auction.id is '拍卖场次主键 ID';
comment on column auction.listing_id is '关联商品 ID';
comment on column auction.seller_id is '卖家用户 ID';
comment on column auction.attempt_no is '同商品第几次拍卖尝试（从 1 递增）';
comment on column auction.start_price is '本场起拍价快照';
comment on column auction.current_price is '当前最高有效出价（无出价时等于起拍价）';
comment on column auction.bid_count is '本场有效出价次数冗余计数';
comment on column auction.status is '拍卖状态：SCHEDULED / LIVE / ENDED / UNSOLD / CANCELLED';
comment on column auction.start_time is '开拍时间（UTC）';
comment on column auction.end_time is '截拍时间（UTC，含防狙击顺延）';
comment on column auction.extension_seconds is '累计防狙击顺延秒数';
comment on column auction.highest_bidder_id is '当前最高出价者用户 ID';
comment on column auction.highest_bid_id is '当前最高出价记录 ID';
comment on column auction.create_time is '创建时间（UTC）';
comment on column auction.update_time is '更新时间（UTC）';
comment on column auction.is_deleted is '逻辑删除标记';
comment on column auction.version is '乐观锁版本号';

create table bid (
    id               bigint generated always as identity,
    auction_id       bigint         not null,
    bidder_id        bigint         not null,
    amount           numeric(18, 2) not null,
    deposit_required numeric(18, 2) not null,
    idempotency_key  varchar(128)   not null,
    status           varchar(16)    not null default 'VALID',
    create_time      timestamptz    not null default current_timestamp,
    update_time      timestamptz    not null default current_timestamp,
    is_deleted       boolean        not null default false,
    version          bigint         not null default 0,
    constraint pk_bid primary key (id),
    constraint uk_bid_idempotency unique (auction_id, bidder_id, idempotency_key),
    constraint ck_bid_amount check (amount > 0),
    constraint ck_bid_deposit check (deposit_required >= 0),
    constraint ck_bid_status check (status in ('VALID', 'CANCELLED'))
);

create index idx_bid_auction_amount on bid (auction_id, amount desc, id desc)
    where is_deleted = false and status = 'VALID';
create index idx_bid_bidder_id on bid (bidder_id, id desc)
    where is_deleted = false;

comment on table bid is '不可变拍卖出价记录表';
comment on column bid.id is '出价主键 ID';
comment on column bid.auction_id is '关联拍卖场次 ID';
comment on column bid.bidder_id is '出价买家用户 ID';
comment on column bid.amount is '出价金额';
comment on column bid.deposit_required is '该出价对应的买家应冻结保证金金额';
comment on column bid.idempotency_key is '客户端出价幂等键';
comment on column bid.status is '出价状态：VALID / CANCELLED';
comment on column bid.create_time is '创建时间（UTC）';
comment on column bid.update_time is '更新时间（UTC）';
comment on column bid.is_deleted is '逻辑删除标记';
comment on column bid.version is '乐观锁版本号';

create table deposit_hold (
    id           bigint generated always as identity,
    auction_id   bigint         not null,
    user_id      bigint         not null,
    deposit_type varchar(16)    not null,
    amount       numeric(18, 2) not null,
    status       varchar(20)    not null default 'HELD',
    business_key varchar(160)   not null,
    create_time  timestamptz    not null default current_timestamp,
    update_time  timestamptz    not null default current_timestamp,
    is_deleted   boolean        not null default false,
    version      bigint         not null default 0,
    constraint pk_deposit_hold primary key (id),
    constraint uk_deposit_hold_subject unique (auction_id, user_id, deposit_type),
    constraint uk_deposit_hold_business unique (business_key),
    constraint ck_deposit_type check (deposit_type in ('BUYER', 'SELLER')),
    constraint ck_deposit_amount check (amount > 0),
    constraint ck_deposit_status check (status in ('HELD', 'RELEASED', 'CONSUMED', 'COMPENSATED'))
);

comment on table deposit_hold is '拍卖买卖双方保证金冻结凭据表';
comment on column deposit_hold.id is '保证金记录主键 ID';
comment on column deposit_hold.auction_id is '关联拍卖场次 ID';
comment on column deposit_hold.user_id is '被冻结资金用户 ID';
comment on column deposit_hold.deposit_type is '保证金角色类型：BUYER / SELLER';
comment on column deposit_hold.amount is '当前冻结保证金金额';
comment on column deposit_hold.status is '保证金状态：HELD / RELEASED / CONSUMED / COMPENSATED';
comment on column deposit_hold.business_key is '全局唯一资金幂等业务键';
comment on column deposit_hold.create_time is '创建时间（UTC）';
comment on column deposit_hold.update_time is '更新时间（UTC）';
comment on column deposit_hold.is_deleted is '逻辑删除标记';
comment on column deposit_hold.version is '乐观锁版本号';

-- ----------------------------------------------------------------------------
-- 4. 钱包与不可变资金账本域
-- ----------------------------------------------------------------------------
create table wallet_account (
    id                bigint generated always as identity,
    account_code      varchar(80)    not null,
    owner_type        varchar(16)    not null,
    owner_id          bigint,
    available_balance numeric(18, 2) not null default 0,
    frozen_balance    numeric(18, 2) not null default 0,
    create_time       timestamptz    not null default current_timestamp,
    update_time       timestamptz    not null default current_timestamp,
    is_deleted        boolean        not null default false,
    version           bigint         not null default 0,
    constraint pk_wallet_account primary key (id),
    constraint uk_wallet_account_code unique (account_code),
    constraint ck_wallet_owner_type check (owner_type in ('USER', 'PLATFORM')),
    constraint ck_wallet_owner check (
        (owner_type = 'USER' and owner_id is not null)
        or (owner_type = 'PLATFORM' and owner_id is null)),
    constraint ck_wallet_balance check (available_balance >= 0 and frozen_balance >= 0)
);

create unique index uk_wallet_user_owner on wallet_account (owner_id)
    where owner_type = 'USER' and is_deleted = false;

insert into wallet_account (account_code, owner_type, owner_id, available_balance, frozen_balance)
values ('PLATFORM_ESCROW', 'PLATFORM', null, 0, 0),
       ('PLATFORM_REVENUE', 'PLATFORM', null, 0, 0),
       ('PLATFORM_RECHARGE', 'PLATFORM', null, 0, 0)
on conflict (account_code) do nothing;

comment on table wallet_account is '用户及平台专用虚拟钱包账户表';
comment on column wallet_account.id is '钱包账户主键 ID';
comment on column wallet_account.account_code is '稳定账户编码（兼作多账户转账全局加锁排序键）';
comment on column wallet_account.owner_type is '账户归属类型：USER / PLATFORM';
comment on column wallet_account.owner_id is '用户 ID（平台专用账户为 NULL）';
comment on column wallet_account.available_balance is '可用余额';
comment on column wallet_account.frozen_balance is '冻结余额';
comment on column wallet_account.create_time is '创建时间（UTC）';
comment on column wallet_account.update_time is '更新时间（UTC）';
comment on column wallet_account.is_deleted is '逻辑删除标记';
comment on column wallet_account.version is '乐观锁版本号';

create table wallet_transaction (
    id               bigint generated always as identity,
    account_id       bigint         not null,
    business_key     varchar(160)   not null,
    transaction_type varchar(64)    not null,
    available_change numeric(18, 2) not null,
    frozen_change    numeric(18, 2) not null,
    available_after  numeric(18, 2) not null,
    frozen_after     numeric(18, 2) not null,
    remark           varchar(500),
    create_time      timestamptz    not null default current_timestamp,
    update_time      timestamptz    not null default current_timestamp,
    constraint pk_wallet_transaction primary key (id),
    constraint uk_wallet_transaction_business unique (account_id, business_key),
    constraint ck_wallet_transaction_after check (available_after >= 0 and frozen_after >= 0)
);

create index idx_wallet_transaction_account on wallet_transaction (account_id, id desc);

comment on table wallet_transaction is '不可变资金流水账本表（用于对账与审计）';
comment on column wallet_transaction.id is '流水主键 ID';
comment on column wallet_transaction.account_id is '关联钱包账户 ID';
comment on column wallet_transaction.business_key is '账户内唯一幂等业务键';
comment on column wallet_transaction.transaction_type is '资金流水类型编码';
comment on column wallet_transaction.available_change is '可用余额变动额（可正可负）';
comment on column wallet_transaction.frozen_change is '冻结余额变动额（可正可负）';
comment on column wallet_transaction.available_after is '变动后可用余额快照';
comment on column wallet_transaction.frozen_after is '变动后冻结余额快照';
comment on column wallet_transaction.remark is '脱敏业务备注';
comment on column wallet_transaction.create_time is '创建时间（UTC）';
comment on column wallet_transaction.update_time is '更新时间（UTC）';

-- ----------------------------------------------------------------------------
-- 5. 销售渠道、交易订单、售后争议与秒杀预占域
-- ----------------------------------------------------------------------------
create table sale_channel (
    id                  bigint generated always as identity,
    listing_id          bigint         not null,
    channel             varchar(16)    not null,
    status              varchar(20)    not null,
    price               numeric(18, 2) not null,
    starts_at           timestamptz    not null,
    ends_at             timestamptz    not null,
    order_id            bigint,
    decision_status     varchar(16),
    decision_value      varchar(24),
    decision_expires_at timestamptz,
    create_time         timestamptz    not null default current_timestamp,
    update_time         timestamptz    not null default current_timestamp,
    is_deleted          boolean        not null default false,
    version             bigint         not null default 0,
    constraint pk_sale_channel primary key (id),
    constraint ck_sale_channel_type check (channel in ('AUCTION', 'SECKILL', 'SHOP')),
    constraint ck_sale_channel_status check (status in ('SCHEDULED', 'ACTIVE', 'SOLD', 'UNSOLD', 'CANCELLED')),
    constraint ck_sale_channel_price check (price > 0),
    constraint ck_sale_channel_time check (ends_at > starts_at),
    constraint ck_sale_channel_decision_status check (
        decision_status is null or decision_status in ('WAITING', 'DECIDED', 'EXPIRED')),
    constraint ck_sale_channel_decision_value check (
        decision_value is null or decision_value in ('REAUCTION', 'SECKILL', 'RETURN_INVENTORY')),
    constraint ck_sale_channel_decision_window check (
        (decision_status is null and decision_expires_at is null)
        or (decision_status is not null and decision_expires_at is not null))
);

create unique index uk_sale_channel_open_listing on sale_channel (listing_id)
    where is_deleted = false and status in ('SCHEDULED', 'ACTIVE', 'SOLD');
create index idx_sale_channel_due on sale_channel (ends_at, id)
    where is_deleted = false and status = 'ACTIVE';
create index idx_sale_channel_decision_due on sale_channel (decision_expires_at, id)
    where is_deleted = false and decision_status = 'WAITING';

comment on table sale_channel is '商品单一有效销售渠道及流拍决策记录表';
comment on column sale_channel.id is '渠道记录主键 ID';
comment on column sale_channel.listing_id is '关联商品 ID';
comment on column sale_channel.channel is '渠道类型：AUCTION / SECKILL / SHOP';
comment on column sale_channel.status is '渠道状态：SCHEDULED / ACTIVE / SOLD / UNSOLD / CANCELLED';
comment on column sale_channel.price is '渠道售卖价格快照';
comment on column sale_channel.starts_at is '渠道开始时间（UTC）';
comment on column sale_channel.ends_at is '渠道结束时间（UTC）';
comment on column sale_channel.order_id is '成交消耗该单件库存的订单 ID';
comment on column sale_channel.decision_status is '流拍决策状态：WAITING / DECIDED / EXPIRED';
comment on column sale_channel.decision_value is '卖家决策：REAUCTION / SECKILL / RETURN_INVENTORY';
comment on column sale_channel.decision_expires_at is '流拍决策截止时间（UTC）';
comment on column sale_channel.create_time is '创建时间（UTC）';
comment on column sale_channel.update_time is '更新时间（UTC）';
comment on column sale_channel.is_deleted is '逻辑删除标记';
comment on column sale_channel.version is '乐观锁版本号';

create table trade_order (
    id                       bigint generated always as identity,
    order_no                 varchar(40)    not null,
    listing_id               bigint         not null,
    auction_id               bigint,
    seller_id                bigint         not null,
    buyer_id                 bigint         not null,
    source_type              varchar(16)    not null,
    amount                   numeric(18, 2) not null,
    deposit_applied          numeric(18, 2) not null default 0,
    status                   varchar(32)    not null,
    payment_deadline         timestamptz,
    ship_deadline            timestamptz,
    shipped_at               timestamptz,
    receipt_deadline         timestamptz,
    received_at              timestamptz,
    dispute_deadline         timestamptz,
    escrow_amount            numeric(18, 2) not null default 0,
    is_offered_second_chance boolean        not null default false,
    payment_key              varchar(128),
    paid_at                  timestamptz,
    carrier                  varchar(80),
    tracking_no              varchar(120),
    create_time              timestamptz    not null default current_timestamp,
    update_time              timestamptz    not null default current_timestamp,
    is_deleted               boolean        not null default false,
    version                  bigint         not null default 0,
    constraint pk_trade_order primary key (id),
    constraint uk_trade_order_no unique (order_no),
    constraint uk_trade_order_payment_key unique (payment_key),
    constraint ck_trade_order_source check (source_type in ('AUCTION', 'SECKILL', 'SHOP')),
    constraint ck_trade_order_amount check (amount > 0 and deposit_applied >= 0 and escrow_amount >= 0),
    constraint ck_trade_order_parties check (seller_id <> buyer_id),
    constraint ck_trade_order_status check (status in (
        'PENDING_PAYMENT', 'PAID', 'SHIPPED', 'RECEIVED', 'DISPUTED',
        'COMPLETED', 'BUYER_DEFAULTED', 'CANCELLED', 'SECOND_CHANCE'))
);

create unique index uk_trade_order_live_listing on trade_order (listing_id)
    where is_deleted = false and status in (
        'PENDING_PAYMENT', 'SECOND_CHANCE', 'PAID', 'SHIPPED', 'RECEIVED', 'DISPUTED');
create index idx_trade_order_due on trade_order (status, payment_deadline, ship_deadline,
                                                 receipt_deadline, dispute_deadline)
    where is_deleted = false;
create index idx_trade_order_buyer on trade_order (buyer_id, id desc) where is_deleted = false;
create index idx_trade_order_seller on trade_order (seller_id, id desc) where is_deleted = false;

comment on table trade_order is '交易订单主表（聚焦支付、担保与履约事实，争议与秒杀预占独立拆表）';
comment on column trade_order.id is '订单主键 ID';
comment on column trade_order.order_no is '对外展示唯一订单编号';
comment on column trade_order.listing_id is '关联商品 ID';
comment on column trade_order.auction_id is '来源拍卖场次 ID（非拍卖订单为 NULL）';
comment on column trade_order.seller_id is '卖家用户 ID';
comment on column trade_order.buyer_id is '买家用户 ID';
comment on column trade_order.source_type is '订单来源渠道：AUCTION / SECKILL / SHOP';
comment on column trade_order.amount is '订单成交总金额';
comment on column trade_order.deposit_applied is '本单抵扣的买家保证金金额';
comment on column trade_order.status is '订单状态机当前状态';
comment on column trade_order.payment_deadline is '付款截止时间（UTC）';
comment on column trade_order.ship_deadline is '卖家发货截止时间（UTC）';
comment on column trade_order.shipped_at is '卖家发货时间（UTC）';
comment on column trade_order.receipt_deadline is '系统自动确认收货截止时间（UTC）';
comment on column trade_order.received_at is '买家收货或自动收货时间（UTC）';
comment on column trade_order.dispute_deadline is '售后争议窗口截止时间（UTC）';
comment on column trade_order.escrow_amount is '平台担保账户托管金额';
comment on column trade_order.is_offered_second_chance is '是否已消耗一次第二高顺延要约资格';
comment on column trade_order.payment_key is '付款请求唯一幂等键';
comment on column trade_order.paid_at is '货款入托管时间（UTC）';
comment on column trade_order.carrier is '物流承运商';
comment on column trade_order.tracking_no is '物流运单号';
comment on column trade_order.create_time is '创建时间（UTC）';
comment on column trade_order.update_time is '更新时间（UTC）';
comment on column trade_order.is_deleted is '逻辑删除标记';
comment on column trade_order.version is '乐观锁版本号';

create table order_dispute (
    id          bigint generated always as identity,
    order_id    bigint        not null,
    listing_id  bigint        not null,
    buyer_id    bigint        not null,
    seller_id   bigint        not null,
    status      varchar(16)   not null default 'OPEN',
    reason      varchar(2000) not null,
    evidence    text,
    resolution  varchar(2000),
    resolved_by bigint,
    opened_at   timestamptz   not null default current_timestamp,
    resolved_at timestamptz,
    create_time timestamptz   not null default current_timestamp,
    update_time timestamptz   not null default current_timestamp,
    is_deleted  boolean       not null default false,
    version     bigint        not null default 0,
    constraint pk_order_dispute primary key (id),
    constraint ck_order_dispute_status check (status in ('OPEN', 'RESOLVED')),
    constraint ck_order_dispute_reason check (length(btrim(reason)) > 0)
);

create unique index uk_order_dispute_open_order on order_dispute (order_id)
    where is_deleted = false and status = 'OPEN';
create index idx_order_dispute_order on order_dispute (order_id, id desc)
    where is_deleted = false;

comment on table order_dispute is '订单售后争议与平台裁决记录表';
comment on column order_dispute.id is '争议主键 ID';
comment on column order_dispute.order_id is '关联交易订单 ID';
comment on column order_dispute.listing_id is '关联商品 ID';
comment on column order_dispute.buyer_id is '发起争议买家 ID';
comment on column order_dispute.seller_id is '被申诉卖家 ID';
comment on column order_dispute.status is '争议状态：OPEN / RESOLVED';
comment on column order_dispute.reason is '买家发起争议原因';
comment on column order_dispute.evidence is '买家举证材料摘要';
comment on column order_dispute.resolution is '运营裁决结论说明';
comment on column order_dispute.resolved_by is '裁决管理员用户 ID';
comment on column order_dispute.opened_at is '争议发起时间（UTC）';
comment on column order_dispute.resolved_at is '争议裁决完成时间（UTC）';
comment on column order_dispute.create_time is '创建时间（UTC）';
comment on column order_dispute.update_time is '更新时间（UTC）';
comment on column order_dispute.is_deleted is '逻辑删除标记';
comment on column order_dispute.version is '乐观锁版本号';

create table seckill_reservation (
    id              bigint generated always as identity,
    order_id        bigint       not null,
    listing_id      bigint       not null,
    channel_id      bigint,
    buyer_id        bigint       not null,
    reservation_key varchar(128) not null,
    status          varchar(16)  not null default 'RESERVED',
    expires_at      timestamptz  not null,
    create_time     timestamptz  not null default current_timestamp,
    update_time     timestamptz  not null default current_timestamp,
    is_deleted      boolean      not null default false,
    version         bigint       not null default 0,
    constraint pk_seckill_reservation primary key (id),
    constraint uk_seckill_reservation_key unique (reservation_key),
    constraint uk_seckill_reservation_order unique (order_id),
    constraint ck_seckill_reservation_status check (status in ('RESERVED', 'ORDERED', 'EXPIRED'))
);

create index idx_seckill_reservation_expired on seckill_reservation (expires_at, id)
    where is_deleted = false and status = 'RESERVED';

comment on table seckill_reservation is '秒杀库存 15 分钟预占与过期回收记录表';
comment on column seckill_reservation.id is '预占主键 ID';
comment on column seckill_reservation.order_id is '关联交易订单 ID';
comment on column seckill_reservation.listing_id is '关联秒杀商品 ID';
comment on column seckill_reservation.channel_id is '关联销售渠道 ID';
comment on column seckill_reservation.buyer_id is '抢购买家 ID';
comment on column seckill_reservation.reservation_key is 'Redis Lua 预占唯一令牌';
comment on column seckill_reservation.status is '预占状态：RESERVED / ORDERED / EXPIRED';
comment on column seckill_reservation.expires_at is '预占过期时间（UTC）';
comment on column seckill_reservation.create_time is '创建时间（UTC）';
comment on column seckill_reservation.update_time is '更新时间（UTC）';
comment on column seckill_reservation.is_deleted is '逻辑删除标记';
comment on column seckill_reservation.version is '乐观锁版本号';

-- ----------------------------------------------------------------------------
-- 6. 买卖私信与风险初筛域
-- ----------------------------------------------------------------------------
create table conversation (
    id                       bigint generated always as identity,
    listing_id               bigint      not null,
    buyer_id                 bigint      not null,
    seller_id                bigint      not null,
    status                   varchar(16) not null default 'OPEN',
    last_sequence            bigint      not null default 0,
    buyer_last_read_sequence bigint      not null default 0,
    seller_last_read_sequence bigint     not null default 0,
    create_time              timestamptz not null default current_timestamp,
    update_time              timestamptz not null default current_timestamp,
    is_deleted               boolean     not null default false,
    version                  bigint      not null default 0,
    constraint pk_conversation primary key (id),
    constraint uk_conversation_buyer_listing unique (buyer_id, listing_id),
    constraint ck_conversation_parties check (buyer_id <> seller_id),
    constraint ck_conversation_status check (status in ('OPEN', 'CLOSED')),
    constraint ck_conversation_sequence check (
        last_sequence >= 0 and buyer_last_read_sequence between 0 and last_sequence
        and seller_last_read_sequence between 0 and last_sequence)
);

create index idx_conversation_seller on conversation (seller_id, id desc) where is_deleted = false;

comment on table conversation is '买卖双方私信会话及单调已读游标表';
comment on column conversation.id is '会话主键 ID';
comment on column conversation.listing_id is '关联商品 ID';
comment on column conversation.buyer_id is '买家用户 ID';
comment on column conversation.seller_id is '卖家用户 ID';
comment on column conversation.status is '会话状态：OPEN / CLOSED';
comment on column conversation.last_sequence is '当前已分配最大消息序号';
comment on column conversation.buyer_last_read_sequence is '买家已读最大序号';
comment on column conversation.seller_last_read_sequence is '卖家已读最大序号';
comment on column conversation.create_time is '创建时间（UTC）';
comment on column conversation.update_time is '更新时间（UTC）';
comment on column conversation.is_deleted is '逻辑删除标记';
comment on column conversation.version is '乐观锁版本号';

create table message (
    id                       bigint generated always as identity,
    conversation_id          bigint      not null,
    sender_id                bigint      not null,
    sequence_no              bigint      not null,
    content                  text        not null,
    risk_level               varchar(16),
    risk_categories          varchar(500),
    risk_evidence            varchar(2000),
    is_requires_human_review boolean     not null default false,
    create_time              timestamptz not null default current_timestamp,
    update_time              timestamptz not null default current_timestamp,
    is_deleted               boolean     not null default false,
    version                  bigint      not null default 0,
    constraint pk_message primary key (id),
    constraint uk_message_sequence unique (conversation_id, sequence_no),
    constraint ck_message_sequence check (sequence_no > 0),
    constraint ck_message_content check (length(btrim(content)) > 0 and char_length(content) <= 4000),
    constraint ck_message_risk check (risk_level is null or risk_level in ('LOW', 'MEDIUM', 'HIGH'))
);

create index idx_message_conversation_sequence on message (conversation_id, sequence_no);
create index idx_message_risk_review on message (id desc)
    where is_deleted = false and risk_level in ('MEDIUM', 'HIGH');

comment on table message is '私信持久化消息及 AI 站外导流风险初筛表';
comment on column message.id is '消息主键 ID';
comment on column message.conversation_id is '关联私信会话 ID';
comment on column message.sender_id is '发送者用户 ID';
comment on column message.sequence_no is '会话内单调递增消息序号';
comment on column message.content is '消息正文';
comment on column message.risk_level is 'AI 风险等级建议：LOW / MEDIUM / HIGH';
comment on column message.risk_categories is '逗号分隔风险类别标签';
comment on column message.risk_evidence is 'AI 风险识别依据说明';
comment on column message.is_requires_human_review is '是否建议人工运营复核';
comment on column message.create_time is '创建时间（UTC）';
comment on column message.update_time is '更新时间（UTC）';
comment on column message.is_deleted is '逻辑删除标记';
comment on column message.version is '乐观锁版本号';

-- ----------------------------------------------------------------------------
-- 7. AI 任务观测、Copilot 多轮会话与 HITL 审批闭环域
-- ----------------------------------------------------------------------------
create table ai_task (
    id                bigint generated always as identity,
    user_id           bigint,
    listing_id        bigint,
    review_generation bigint,
    task_type         varchar(40)  not null,
    status            varchar(16)  not null default 'QUEUED',
    input_summary     text,
    output_summary    text,
    model_name        varchar(100),
    prompt_version    varchar(32),
    prompt_tokens     integer,
    completion_tokens integer,
    latency_ms        bigint,
    trace_id          varchar(64),
    error_code        varchar(100),
    create_time       timestamptz  not null default current_timestamp,
    update_time       timestamptz  not null default current_timestamp,
    is_deleted        boolean      not null default false,
    version           bigint       not null default 0,
    constraint pk_ai_task primary key (id),
    constraint ck_ai_task_status check (status in ('QUEUED', 'RUNNING', 'SUCCEEDED', 'FAILED', 'FALLBACK')),
    constraint ck_ai_task_tokens check (
        (prompt_tokens is null or prompt_tokens >= 0)
        and (completion_tokens is null or completion_tokens >= 0)
        and (latency_ms is null or latency_ms >= 0))
);

create index idx_ai_task_user on ai_task (user_id, id desc) where is_deleted = false;
create index idx_ai_task_listing on ai_task (listing_id, review_generation) where is_deleted = false;
create index idx_ai_task_created on ai_task (create_time desc) where is_deleted = false;

comment on table ai_task is 'AI 异步结构化任务及模型可观测指标表';
comment on column ai_task.id is 'AI 任务主键 ID';
comment on column ai_task.user_id is '触发用户 ID';
comment on column ai_task.listing_id is '关联商品 ID';
comment on column ai_task.review_generation is '审核任务对应的商品提审代数';
comment on column ai_task.task_type is 'AI 能力编码';
comment on column ai_task.status is '任务状态：QUEUED / RUNNING / SUCCEEDED / FAILED / FALLBACK';
comment on column ai_task.input_summary is '脱敏输入摘要';
comment on column ai_task.output_summary is '结构化输出摘要';
comment on column ai_task.model_name is '实际调用的模型名称';
comment on column ai_task.prompt_version is 'Prompt 模板版本号';
comment on column ai_task.prompt_tokens is '输入 Token 消耗量';
comment on column ai_task.completion_tokens is '输出 Token 消耗量';
comment on column ai_task.latency_ms is '端到端调用延迟（毫秒）';
comment on column ai_task.trace_id is '跨语言分布式链路追踪 Trace ID';
comment on column ai_task.error_code is '失败或降级稳定错误码';
comment on column ai_task.create_time is '创建时间（UTC）';
comment on column ai_task.update_time is '更新时间（UTC）';
comment on column ai_task.is_deleted is '逻辑删除标记';
comment on column ai_task.version is '乐观锁版本号';

create table ai_conversation (
    id              bigint generated always as identity,
    thread_id       varchar(64)  not null,
    user_id         bigint       not null,
    title           varchar(120) not null,
    last_intent     varchar(32),
    message_count   integer      not null default 0,
    last_message_at timestamptz  not null default current_timestamp,
    create_time     timestamptz  not null default current_timestamp,
    update_time     timestamptz  not null default current_timestamp,
    is_deleted      boolean      not null default false,
    version         bigint       not null default 0,
    constraint pk_ai_conversation primary key (id),
    constraint uk_ai_conversation_thread unique (thread_id),
    constraint ck_ai_conversation_msg_count check (message_count >= 0)
);

create index idx_ai_conversation_user on ai_conversation (user_id, last_message_at desc, id desc)
    where is_deleted = false;

comment on table ai_conversation is 'AI Copilot 多轮对话会话头表（与 LangGraph thread_id 一一对应）';
comment on column ai_conversation.id is '会话主键 ID';
comment on column ai_conversation.thread_id is 'LangGraph 持久化线程唯一标识';
comment on column ai_conversation.user_id is '归属用户 ID（严格隔离）';
comment on column ai_conversation.title is '会话标题（取首轮提问摘要）';
comment on column ai_conversation.last_intent is '最近一轮路由意图';
comment on column ai_conversation.message_count is '会话累计消息条数';
comment on column ai_conversation.last_message_at is '最近活跃时间（UTC）';
comment on column ai_conversation.create_time is '创建时间（UTC）';
comment on column ai_conversation.update_time is '更新时间（UTC）';
comment on column ai_conversation.is_deleted is '逻辑删除标记';
comment on column ai_conversation.version is '乐观锁版本号';

create table ai_message (
    id                bigint generated always as identity,
    conversation_id   bigint       not null,
    role              varchar(16)  not null,
    content           text         not null,
    intent            varchar(32),
    citations_json    jsonb        not null default '[]'::jsonb,
    trace_steps_json  jsonb        not null default '[]'::jsonb,
    model_name        varchar(100),
    prompt_tokens     integer,
    completion_tokens integer,
    latency_ms        bigint,
    is_cache_hit      boolean      not null default false,
    trace_id          varchar(64),
    create_time       timestamptz  not null default current_timestamp,
    update_time       timestamptz  not null default current_timestamp,
    is_deleted        boolean      not null default false,
    constraint pk_ai_message primary key (id),
    constraint ck_ai_message_role check (role in ('USER', 'ASSISTANT')),
    constraint ck_ai_message_citations_array check (jsonb_typeof(citations_json) = 'array'),
    constraint ck_ai_message_steps_array check (jsonb_typeof(trace_steps_json) = 'array')
);

create index idx_ai_message_conversation on ai_message (conversation_id, id asc)
    where is_deleted = false;

comment on table ai_message is 'AI Copilot 多轮消息、RAG 引用及推理轨迹持久化表';
comment on column ai_message.id is '消息主键 ID';
comment on column ai_message.conversation_id is '关联 ai_conversation.id';
comment on column ai_message.role is '消息角色：USER / ASSISTANT';
comment on column ai_message.content is '消息 Markdown 正文';
comment on column ai_message.intent is '本轮路由意图（仅 ASSISTANT 填充）';
comment on column ai_message.citations_json is '知识库引用数组快照（供抽屉溯源展示）';
comment on column ai_message.trace_steps_json is 'Agent 推理与工具调用轨迹数组';
comment on column ai_message.model_name is '本轮使用的模型名称';
comment on column ai_message.prompt_tokens is '输入 Token 消耗量';
comment on column ai_message.completion_tokens is '输出 Token 消耗量';
comment on column ai_message.latency_ms is '本轮端到端耗时（毫秒）';
comment on column ai_message.is_cache_hit is '是否命中规则库语义缓存';
comment on column ai_message.trace_id is '跨语言链路 Trace ID';
comment on column ai_message.create_time is '创建时间（UTC）';
comment on column ai_message.update_time is '更新时间（UTC）';
comment on column ai_message.is_deleted is '逻辑删除标记';

create table ai_approval_action (
    id              bigint generated always as identity,
    thread_id       varchar(64)  not null,
    conversation_id bigint       not null,
    user_id         bigint       not null,
    listing_id      bigint,
    action_type     varchar(32)  not null,
    payload_json    jsonb        not null default '{}'::jsonb,
    status          varchar(16)  not null default 'PENDING',
    reject_reason   varchar(500),
    executed_at     timestamptz,
    idempotency_key varchar(128),
    create_time     timestamptz  not null default current_timestamp,
    update_time     timestamptz  not null default current_timestamp,
    is_deleted      boolean      not null default false,
    version         bigint       not null default 0,
    constraint pk_ai_approval_action primary key (id),
    constraint ck_ai_approval_type check (action_type in ('PRICE_CHANGE', 'TAKEDOWN')),
    constraint ck_ai_approval_status check (status in ('PENDING', 'APPROVED', 'REJECTED', 'EXECUTED', 'FAILED'))
);

create unique index uk_ai_approval_pending_thread on ai_approval_action (thread_id)
    where is_deleted = false and status = 'PENDING';
create unique index uk_ai_approval_idempotency on ai_approval_action (idempotency_key)
    where idempotency_key is not null;
create index idx_ai_approval_user on ai_approval_action (user_id, id desc)
    where is_deleted = false;

comment on table ai_approval_action is 'AI Copilot HITL 写操作审批提案与事务级幂等执行表';
comment on column ai_approval_action.id is '审批提案主键 ID';
comment on column ai_approval_action.thread_id is '关联 LangGraph 中断线程 ID';
comment on column ai_approval_action.conversation_id is '关联 ai_conversation.id';
comment on column ai_approval_action.user_id is '发起并有权审批的用户 ID（防越权校验基线）';
comment on column ai_approval_action.listing_id is '目标操作商品 ID';
comment on column ai_approval_action.action_type is '写操作类型：PRICE_CHANGE / TAKEDOWN';
comment on column ai_approval_action.payload_json is '待执行参数快照（如原价、目标价、原因）';
comment on column ai_approval_action.status is '审批执行状态：PENDING / APPROVED / REJECTED / EXECUTED / FAILED';
comment on column ai_approval_action.reject_reason is '用户拒绝或执行失败说明';
comment on column ai_approval_action.executed_at is '业务事务执行完成时间（UTC）';
comment on column ai_approval_action.idempotency_key is '审批确认幂等键';
comment on column ai_approval_action.create_time is '创建时间（UTC）';
comment on column ai_approval_action.update_time is '更新时间（UTC）';
comment on column ai_approval_action.is_deleted is '逻辑删除标记';
comment on column ai_approval_action.version is '乐观锁版本号';

-- ----------------------------------------------------------------------------
-- 8. 统一审计、接口幂等与可靠消息基础设施域
-- ----------------------------------------------------------------------------
create table audit_log (
    id              bigint generated always as identity,
    actor_id        bigint,
    subject_user_id bigint,
    action          varchar(64)   not null,
    resource_type   varchar(32)   not null,
    resource_id     bigint,
    before_state    varchar(4000),
    after_state     varchar(4000),
    change_value    integer,
    reason          varchar(2000),
    create_time     timestamptz   not null default current_timestamp,
    update_time     timestamptz   not null default current_timestamp,
    is_deleted      boolean       not null default false,
    version         bigint        not null default 0,
    constraint pk_audit_log primary key (id),
    constraint ck_audit_log_action check (length(btrim(action)) > 0)
);

create index idx_audit_log_subject_action on audit_log (subject_user_id, action, id desc)
    where is_deleted = false;
create index idx_audit_log_resource on audit_log (resource_type, resource_id, id desc)
    where is_deleted = false;

comment on table audit_log is '审核、信用分、账号处置与争议裁决统一审计日志表';
comment on column audit_log.id is '审计主键 ID';
comment on column audit_log.actor_id is '操作人 ID（系统自动执行为 NULL）';
comment on column audit_log.subject_user_id is '受影响的目标用户 ID';
comment on column audit_log.action is '稳定审计动作编码';
comment on column audit_log.resource_type is '受影响资源类型';
comment on column audit_log.resource_id is '受影响资源 ID';
comment on column audit_log.before_state is '变更前状态快照';
comment on column audit_log.after_state is '变更后状态快照';
comment on column audit_log.change_value is '数值类变更量（如信用分增减值）';
comment on column audit_log.reason is '业务变更原因';
comment on column audit_log.create_time is '创建时间（UTC）';
comment on column audit_log.update_time is '更新时间（UTC）';
comment on column audit_log.is_deleted is '逻辑删除标记';
comment on column audit_log.version is '乐观锁版本号';

create table idempotency_record (
    id              bigint generated always as identity,
    command_scope   varchar(64)  not null,
    idempotency_key varchar(128) not null,
    request_hash    varchar(64)  not null,
    resource_id     bigint,
    status          varchar(16)  not null default 'PROCESSING',
    create_time     timestamptz  not null default current_timestamp,
    update_time     timestamptz  not null default current_timestamp,
    constraint pk_idempotency_record primary key (id),
    constraint uk_idempotency_record_key unique (command_scope, idempotency_key),
    constraint ck_idempotency_record_status check (status in ('PROCESSING', 'COMPLETED'))
);

create index idx_idempotency_record_created on idempotency_record (create_time);

comment on table idempotency_record is '写命令接口幂等抢占与结果回放表';
comment on column idempotency_record.id is '幂等记录主键 ID';
comment on column idempotency_record.command_scope is '命令域标识';
comment on column idempotency_record.idempotency_key is '客户端传入的幂等键';
comment on column idempotency_record.request_hash is '请求核心参数 SHA-256 摘要（防同键不同参）';
comment on column idempotency_record.resource_id is '首次执行生成的业务资源 ID';
comment on column idempotency_record.status is '幂等状态：PROCESSING / COMPLETED';
comment on column idempotency_record.create_time is '创建时间（UTC）';
comment on column idempotency_record.update_time is '更新时间（UTC）';

create table outbox_event (
    id             bigint generated always as identity,
    event_type     varchar(100)  not null,
    aggregate_type varchar(50)   not null,
    aggregate_id   bigint        not null,
    payload        jsonb         not null,
    status         varchar(16)   not null default 'PENDING',
    available_at   timestamptz   not null default current_timestamp,
    published_at   timestamptz,
    retry_count    integer       not null default 0,
    last_error     varchar(1000),
    create_time    timestamptz   not null default current_timestamp,
    update_time    timestamptz   not null default current_timestamp,
    constraint pk_outbox_event primary key (id),
    constraint ck_outbox_event_status check (status in ('PENDING', 'PUBLISHED', 'FAILED')),
    constraint ck_outbox_event_retry check (retry_count >= 0)
);

create index idx_outbox_event_pending on outbox_event (available_at, id)
    where status in ('PENDING', 'FAILED');

comment on table outbox_event is '事务发件箱表（保障业务落库与 RabbitMQ 投递最终一致）';
comment on column outbox_event.id is '事件主键 ID';
comment on column outbox_event.event_type is '事件路由键';
comment on column outbox_event.aggregate_type is '聚合根类型';
comment on column outbox_event.aggregate_id is '聚合根 ID';
comment on column outbox_event.payload is '事件 JSON 载荷';
comment on column outbox_event.status is '发布状态：PENDING / PUBLISHED / FAILED';
comment on column outbox_event.available_at is '下次可拉取重试时间（UTC）';
comment on column outbox_event.published_at is '确认发布成功时间（UTC）';
comment on column outbox_event.retry_count is '累计发布重试次数';
comment on column outbox_event.last_error is '最近一次发布失败原因';
comment on column outbox_event.create_time is '创建时间（UTC）';
comment on column outbox_event.update_time is '更新时间（UTC）';

create table consumed_event (
    id            bigint generated always as identity,
    event_id      bigint        not null,
    consumer_name varchar(80)   not null,
    status        varchar(16)   not null default 'PROCESSING',
    retry_count   integer       not null default 0,
    last_error    varchar(1000),
    started_at    timestamptz   not null default current_timestamp,
    completed_at  timestamptz,
    create_time   timestamptz   not null default current_timestamp,
    update_time   timestamptz   not null default current_timestamp,
    constraint pk_consumed_event primary key (id),
    constraint uk_consumed_event_consumer unique (event_id, consumer_name),
    constraint ck_consumed_event_status check (status in ('PROCESSING', 'SUCCEEDED', 'FAILED')),
    constraint ck_consumed_event_retry check (retry_count >= 0)
);

create index idx_consumed_event_stale on consumed_event (started_at)
    where status = 'PROCESSING';

comment on table consumed_event is 'MQ 消费者幂等去重表';
comment on column consumed_event.id is '消费记录主键 ID';
comment on column consumed_event.event_id is '来源 outbox_event.id';
comment on column consumed_event.consumer_name is '消费者名称';
comment on column consumed_event.status is '消费状态：PROCESSING / SUCCEEDED / FAILED';
comment on column consumed_event.retry_count is '累计消费重试次数';
comment on column consumed_event.last_error is '最近一次消费失败原因';
comment on column consumed_event.started_at is '本次开始消费时间（UTC）';
comment on column consumed_event.completed_at is '消费完成时间（UTC）';
comment on column consumed_event.create_time is '创建时间（UTC）';
comment on column consumed_event.update_time is '更新时间（UTC）';
