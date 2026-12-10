export interface CategoryOption {
  code: string
  label: string
  subtitle: string
}

/** 平台八大核心通用分类（导航下拉 4×2 展示） */
export const CORE_CATEGORIES: CategoryOption[] = [
  { code: 'PHONE_PC', label: '手机电脑', subtitle: '手机 · 平板 · 笔电 · 外设' },
  { code: 'DIGITAL_AUDIO', label: '数码影音', subtitle: '相机镜头 · 游戏主机 · 音频' },
  { code: 'TOYS_CARDS', label: '潮玩卡牌', subtitle: '限量手办 · 模型 · 评级卡牌' },
  { code: 'FASHION_BAG', label: '鞋服箱包', subtitle: '限量球鞋 · 轻奢箱包 · 服饰' },
  { code: 'WATCH_JEWELRY', label: '腕表配饰', subtitle: '机械腕表 · 首饰 · 书写精品' },
  { code: 'HOME_APPLIANCE', label: '家居家电', subtitle: '精致家电 · 灯具 · 茶器器物' },
  { code: 'SPORTS_MUSIC', label: '运动乐器', subtitle: '户外骑行 · 吉他 · 专业乐器' },
  { code: 'ART_COLLECTIBLE', label: '艺术藏品', subtitle: '版画雕塑 · 名家手作 · 稀缺藏品' },
]

/** 发布页完整分类（含兜底项） */
export const ALL_CATEGORIES: CategoryOption[] = [
  ...CORE_CATEGORIES,
  { code: 'OTHER', label: '其他', subtitle: '更多精选物品' },
]

export function formatMoney(value?: string | number | null): string {
  if (value === undefined || value === null || value === '') return '—'
  const text = String(value)
  const [integer = '0', decimal = ''] = text.split('.')
  const normalizedInteger = integer.replace(/\B(?=(\d{3})+(?!\d))/g, ',')
  return `¥${normalizedInteger}.${(decimal + '00').slice(0, 2)}`
}

export function formatMoneyShort(value?: string | number | null): string {
  if (value === undefined || value === null || value === '') return '—'
  const num = Number(value)
  if (!Number.isFinite(num)) return formatMoney(value)
  if (Number.isInteger(num)) {
    return `¥${num.toLocaleString('zh-CN')}`
  }
  return formatMoney(value)
}

export function calcSavedAmount(original?: string | number | null, current?: string | number | null): number {
  const o = Number(original)
  const c = Number(current)
  if (!Number.isFinite(o) || !Number.isFinite(c) || o <= c) return 0
  return Math.round((o - c) * 100) / 100
}

export function formatDateTime(value?: string | null): string {
  if (!value) return '未设置'
  return new Intl.DateTimeFormat('zh-CN', {
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  }).format(new Date(value))
}

export function formatFullDate(value?: string | null): string {
  if (!value) return '未设置'
  return new Intl.DateTimeFormat('zh-CN', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  }).format(new Date(value))
}

export function toDateTimeLocal(date: Date): string {
  const pad = (part: number) => String(part).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`
}

export function creditLevelText(score?: number | null): string {
  if (score === null || score === undefined) return '实名认证'
  if (score >= 110) return '信用极好'
  if (score >= 95) return '信用优秀'
  if (score >= 80) return '信用良好'
  return '信用正常'
}

export function statusText(status?: string | null): string {
  const labels: Record<string, string> = {
    DRAFT: '草稿',
    PENDING_REVIEW: '审核中',
    APPROVED: '已通过',
    CHANGES_REQUIRED: '待补充修改',
    REJECTED: '未通过',
    SCHEDULED: '即将开拍',
    AUCTION_LIVE: '热拍中',
    WAITING_SELLER_DECISION: '待选择转售',
    SECKILL: '限时秒杀',
    SHOP: '一口价在售',
    RETURNED: '已下架',
    SOLD_PENDING_PAYMENT: '待买家付款',
    ORDER_FULFILLING: '交易进行中',
    PENDING_PAYMENT: '待付款',
    PAID: '待发货',
    SHIPPED: '已发货',
    RECEIVED: '已收货',
    DISPUTED: '售后处理中',
    COMPLETED: '交易完成',
    CANCELLED: '已取消',
    SECOND_CHANCE: '候补待付款',
    BUYER_DEFAULTED: '已逾期关闭',
    LIVE: '竞拍中',
    ENDED: '已截拍',
    UNSOLD: '未拍出',
    ACTIVE: '正常',
    DISABLED: '已停用',
    RESTRICTED: '已限制',
    LOW: '低风险',
    MEDIUM: '中风险',
    HIGH: '高风险',
    PENDING: '待处理',
    MANUAL_PENDING: '待人工审核',
    QUEUED: '排队中',
    RUNNING: '生成中',
    SUCCEEDED: '已完成',
    FAILED: '失败',
    FALLBACK: '暂不可用',
    OPEN: '处理中',
    RESOLVED: '已完结',
    BUYER_WINS: '支持买家',
    SELLER_WINS: '支持卖家',
    BUYER_WITHDRAWS: '买家已撤回',
    RESERVED: '已锁定',
    ORDERED: '已下单',
    EXPIRED: '已过期',
    WAITING: '待处理',
    DECIDED: '已处理',
  }
  return status ? labels[status] || status : '未知'
}

export function categoryText(code?: string | null): string {
  const labels: Record<string, string> = {
    PHONE_PC: '手机电脑',
    DIGITAL_AUDIO: '数码影音',
    TOYS_CARDS: '潮玩卡牌',
    FASHION_BAG: '鞋服箱包',
    WATCH_JEWELRY: '腕表配饰',
    HOME_APPLIANCE: '家居家电',
    SPORTS_MUSIC: '运动乐器',
    ART_COLLECTIBLE: '艺术藏品',
    OTHER: '其他',
  }
  return code ? labels[code] || code : '未分类'
}

export function conditionText(code?: string | null): string {
  const labels: Record<string, string> = {
    NEW: '全新',
    LIKE_NEW: '几乎全新',
    GOOD: '成色良好',
    FAIR: '有使用痕迹',
    POOR: '明显瑕疵',
    FOR_PARTS: '仅作配件',
  }
  return code ? labels[code] || code : '未说明'
}

export function sourceText(source?: string | null): string {
  const labels: Record<string, string> = {
    AUCTION: '拍卖成交',
    SECKILL: '限时秒杀',
    SHOP: '精选商城',
  }
  return source ? labels[source] || source : '平台交易'
}

export function channelText(channel?: string | null): string {
  const labels: Record<string, string> = {
    AUCTION: '实时拍卖',
    SECKILL: '限时秒杀',
    SHOP: '一口价商城',
  }
  return channel ? labels[channel] || channel : '未上架'
}

export function aiTaskTypeText(taskType?: string | null): string {
  const labels: Record<string, string> = {
    LISTING_DRAFT: '发布文案建议',
    LISTING_REVIEW: '上架风险初筛',
    SELLER_ANALYSIS: '售价与出清分析',
    DISPUTE_SUMMARY: '售后证据摘要',
    CHAT_RISK: '消息安全提醒',
  }
  return taskType ? labels[taskType] || taskType : '未记录'
}

export function assetClass(index: number): string {
  const tones = ['tone-celadon', 'tone-sand', 'tone-stone', 'tone-rose']
  return tones[index % tones.length] || 'tone-sand'
}

export function initials(name?: string): string {
  return (name || '访客').trim().slice(0, 1)
}
