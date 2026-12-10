<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  ArrowLeft,
  Bot,
  Clock,
  Gavel,
  MessagesSquare,
  Radio,
  ShieldCheck,
  Sparkles,
  WifiOff,
  Zap,
} from 'lucide-vue-next'
import ProductArtwork from '@/components/ProductArtwork.vue'
import CountdownText from '@/components/CountdownText.vue'
import StatusPill from '@/components/StatusPill.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, createIdempotencyKey, errorMessage } from '@/api/client'
import { useRealtime } from '@/composables/useRealtime'
import { useAuthStore } from '@/stores/auth'
import type {
  AuctionVO,
  BidBroadcastPayload,
  ConversationVO,
  ListingAuctionDetailVO,
  ListingVO,
  OrderVO,
  PublicBidVO,
} from '@/types/api'
import type { ChannelType, MarketLot } from '@/types/catalog'
import { channelForStatus, listingToMarketLot } from '@/utils/catalog'
import { formatDateTime, formatMoney, statusText } from '@/utils/format'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const loading = ref(true)
const acting = ref(false)
const error = ref('')
const listing = ref<ListingVO | null>(null)
const auction = ref<AuctionVO | null>(null)
const recentBids = ref<PublicBidVO[]>([])
const minimumNextBid = ref('0.00')
const channel = ref<ChannelType>('auction')
const bidAmount = ref('')
const priceFlashKey = ref(0)
const extensionBanner = ref('')
const activeImageIndex = ref(0)
const failedImages = ref<Record<string, boolean>>({})

let unsubscribeAuction: (() => void) | null = null
const realtime = useRealtime({
  onError: (msg) => {
    ElMessage.warning(msg)
  },
})

const listingId = computed(() => String(route.params.id))
const lot = computed<MarketLot | null>(() =>
  listing.value ? listingToMarketLot(listing.value, auction.value, 0, channel.value) : null,
)
const galleryUrls = computed(() =>
  (lot.value?.imageUrls || []).filter((url) => !failedImages.value[url]),
)
const activeImageUrl = computed(() => galleryUrls.value[activeImageIndex.value] || galleryUrls.value[0] || null)
const channelLabel = computed(() => ({ auction: '公开拍卖', seckill: '24h 秒杀', shop: '一口价商城' })[channel.value])
const channelTone = computed(() => ({ auction: 'auction', seckill: 'seckill', shop: 'shop' } as const)[channel.value])
const currentPrice = computed(() => lot.value?.price || listing.value?.startPrice || '0.00')
const deadline = computed(() => auction.value?.endTime || null)
const canBid = computed(() => channel.value === 'auction' && listing.value?.status === 'AUCTION_LIVE' && Boolean(auction.value))
const canPurchase = computed(() => listing.value?.status === channel.value.toUpperCase())
const isLeading = computed(() => Boolean(auth.user?.id && auction.value?.highestBidderId === auth.user.id))

function toCents(money: string): bigint {
  const cleaned = money.trim()
  if (!/^\d+(\.\d{1,2})?$/.test(cleaned)) return 0n
  const [whole = '0', fraction = ''] = cleaned.split('.')
  return BigInt(whole) * 100n + BigInt((fraction + '00').slice(0, 2))
}

function centsToMoney(cents: bigint): string {
  const safe = cents < 0n ? 0n : cents
  return `${safe / 100n}.${String(safe % 100n).padStart(2, '0')}`
}

function stepIncrement(value: string): bigint {
  const numeric = Number(value)
  if (!Number.isFinite(numeric)) return 500n
  if (numeric < 100) return 500n
  if (numeric < 1000) return 1000n
  if (numeric < 10000) return 5000n
  return 10000n
}

const quickBidOptions = computed(() => {
  const minCents = toCents(minimumNextBid.value)
  const step = stepIncrement(currentPrice.value)
  return [
    { label: '最低加价', amount: centsToMoney(minCents) },
    { label: '+1 阶', amount: centsToMoney(minCents + step) },
    { label: '+3 阶', amount: centsToMoney(minCents + step * 3n) },
  ]
})

const estimatedDeposit = computed(() => {
  const cents = toCents(bidAmount.value)
  if (cents <= 0n) return '—'
  // 与后端 Money.buyerDeposit 严格一致：出价 5% 向上取整至元，下限 ¥20、上限 ¥2000
  const fivePercentYuanCeil = (cents * 5n + 9999n) / 10000n
  const depositCents = fivePercentYuanCeil * 100n
  const clamped = depositCents < 2000n ? 2000n : depositCents > 200000n ? 200000n : depositCents
  return formatMoney(centsToMoney(clamped))
})

function attachAuctionRealtime(auctionId: string): void {
  if (unsubscribeAuction) {
    unsubscribeAuction()
    unsubscribeAuction = null
  }
  if (!auth.isAuthenticated) return
  realtime.connect()
  unsubscribeAuction = realtime.subscribe<BidBroadcastPayload>(`/topic/auctions/${auctionId}`, (envelope) => {
    if (envelope.type !== 'BID_PLACED' || !envelope.data || !auction.value) return
    const payload = envelope.data
    auction.value = {
      ...auction.value,
      currentPrice: payload.currentPrice || auction.value.currentPrice,
      bidCount: typeof payload.bidCount === 'number' ? payload.bidCount : auction.value.bidCount + 1,
      highestBidderId: payload.bidderId || auction.value.highestBidderId,
      endTime: payload.endTime || auction.value.endTime,
      extensionSeconds: typeof payload.extensionSeconds === 'number' ? payload.extensionSeconds : auction.value.extensionSeconds,
      status: payload.status || auction.value.status,
    }
    const nextMin = payload.minimumNextBid || centsToMoney(toCents(auction.value.currentPrice) + stepIncrement(auction.value.currentPrice))
    minimumNextBid.value = nextMin
    if (toCents(bidAmount.value) < toCents(nextMin)) {
      bidAmount.value = nextMin
    }
    priceFlashKey.value += 1

    if (payload.bidId && !recentBids.value.some((item) => item.id === payload.bidId)) {
      recentBids.value = [
        {
          id: payload.bidId,
          bidderId: payload.bidderId,
          bidderMask: payload.bidderMask || `竞买人***${payload.bidderId.slice(-2)}`,
          amount: payload.currentPrice,
          createdAt: envelope.occurredAt || new Date().toISOString(),
        },
        ...recentBids.value,
      ].slice(0, 20)
    }

    if (payload.extended) {
      extensionBanner.value = `触发防狙击延拍机制，截拍时间已自动顺延至 ${formatDateTime(payload.endTime)}`
    }
  })
}

async function load(): Promise<void> {
  loading.value = true
  error.value = ''
  extensionBanner.value = ''
  try {
    const [detail, auctionDetail] = await Promise.all([
      apiRequest<ListingVO>(`/listings/${listingId.value}`),
      apiRequest<ListingAuctionDetailVO>(`/listings/${listingId.value}/auction`).catch(() => null),
    ])
    listing.value = detail
    auction.value = auctionDetail?.auction || null
    recentBids.value = auctionDetail?.recentBids || []
    channel.value = channelForStatus(detail.status)

    const basePrice = auction.value?.currentPrice || detail.startPrice
    minimumNextBid.value = auctionDetail?.minimumNextBid || centsToMoney(toCents(basePrice) + stepIncrement(basePrice))
    bidAmount.value = minimumNextBid.value

    if (auction.value && auction.value.status === 'LIVE') {
      attachAuctionRealtime(auction.value.id)
    }
  } catch (cause) {
    error.value = errorMessage(cause)
  } finally {
    loading.value = false
  }
}

function requireLogin(): boolean {
  if (auth.isAuthenticated) return true
  void router.push({ path: '/auth', query: { redirect: route.fullPath } })
  return false
}

async function placeBid(): Promise<void> {
  if (!requireLogin() || acting.value) return
  if (!auction.value || !canBid.value) {
    ElMessage.warning('当前拍卖不在可出价状态')
    return
  }
  acting.value = true
  try {
    const response = await apiRequest<{ id: string; amount: string; createdAt: string; auction: AuctionVO }>(
      `/auctions/${auction.value.id}/bids`,
      {
        method: 'POST',
        headers: { 'Idempotency-Key': createIdempotencyKey('bid') },
        body: JSON.stringify({ amount: bidAmount.value }),
      },
    )
    auction.value = response.auction
    const nextMin = centsToMoney(toCents(response.auction.currentPrice) + stepIncrement(response.auction.currentPrice))
    minimumNextBid.value = nextMin
    bidAmount.value = nextMin
    priceFlashKey.value += 1
    if (response.id && !recentBids.value.some((b) => b.id === response.id)) {
      recentBids.value = [
        {
          id: response.id,
          bidderId: auth.user?.id || '',
          bidderMask: `${auth.displayName.slice(0, 1)}***（我）`,
          amount: response.amount,
          createdAt: response.createdAt || new Date().toISOString(),
        },
        ...recentBids.value,
      ].slice(0, 20)
    }
    ElMessage.success('出价成功，对应保证金已按规则冻结')
  } catch (cause) {
    ElMessage.error(errorMessage(cause))
  } finally {
    acting.value = false
  }
}

async function purchase(): Promise<void> {
  if (!requireLogin() || acting.value) return
  if (!canPurchase.value) {
    ElMessage.warning(`当前商品不在${channelLabel.value}可售状态`)
    return
  }
  acting.value = true
  try {
    const order = await apiRequest<OrderVO>(`/${channel.value}/${listingId.value}/orders`, {
      method: 'POST',
      headers: {
        'Idempotency-Key': createIdempotencyKey(channel.value === 'seckill' ? 'seckill-order' : 'shop-order'),
      },
    })
    ElMessage.success('订单已创建，单件库存已为你锁定')
    await router.push(`/orders/${order.id}`)
  } catch (cause) {
    ElMessage.error(errorMessage(cause))
  } finally {
    acting.value = false
  }
}

async function openConversation(): Promise<void> {
  if (!requireLogin() || acting.value) return
  if (listing.value?.sellerId === auth.user?.id) {
    ElMessage.info('这是你发布的拍品，无需向自己发起会话')
    return
  }
  acting.value = true
  try {
    const conversation = await apiRequest<ConversationVO>('/conversations', {
      method: 'POST',
      body: JSON.stringify({ listingId: listingId.value }),
    })
    await router.push({ path: '/messages', query: { conversationId: conversation.id } })
  } catch (cause) {
    ElMessage.error(errorMessage(cause))
  } finally {
    acting.value = false
  }
}

watch(() => route.params.id, () => {
  activeImageIndex.value = 0
  failedImages.value = {}
  void load()
})
onMounted(load)
</script>

<template>
  <div v-if="loading" class="grid gap-8 lg:grid-cols-12">
    <div class="h-96 animate-pulse rounded-2xl border border-slate-200 bg-white lg:col-span-7" />
    <div class="h-96 animate-pulse rounded-2xl border border-slate-200 bg-white lg:col-span-5" />
  </div>

  <div v-else-if="lot && listing" class="space-y-6">
    <!-- Breadcrumb & Header -->
    <div class="flex flex-wrap items-center justify-between gap-3">
      <RouterLink
        to="/auctions"
        class="inline-flex items-center gap-1.5 text-xs font-medium text-slate-500 transition-colors hover:text-slate-900"
      >
        <ArrowLeft :size="14" /> 返回拍场大厅
      </RouterLink>
      <div class="flex items-center gap-2">
        <RouterLink
          :to="{ path: '/assistant', query: { prompt: `请帮我解读拍品 #${listing.id}「${listing.title}」的竞拍保证金与退还规则` } }"
          class="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 transition-colors hover:border-slate-900"
        >
          <Sparkles :size="13" class="text-red-600" /> 问 AI 助手
        </RouterLink>
        <button
          type="button"
          class="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 transition-colors hover:border-slate-900"
          @click="openConversation"
        >
          <MessagesSquare :size="13" /> 联系卖家
        </button>
      </div>
    </div>

    <div class="grid items-start gap-8 lg:grid-cols-12">
      <!-- Left: Photo Gallery + Disclosed Facts + Live Bid Timeline -->
      <div class="space-y-6 lg:col-span-7">
        <div v-if="activeImageUrl" class="space-y-3">
          <div class="relative aspect-[4/3] w-full overflow-hidden rounded-2xl border border-slate-200/80 bg-slate-100">
            <img
              :src="activeImageUrl"
              :alt="listing.title"
              class="h-full w-full object-cover"
              @error="failedImages = { ...failedImages, [activeImageUrl]: true }"
            />
            <span
              class="absolute top-3.5 left-3.5 rounded-lg bg-slate-950/75 px-2.5 py-1 font-mono text-xs font-semibold text-white backdrop-blur-sm"
            >
              {{ lot.lotNo }}
            </span>
          </div>
          <div v-if="galleryUrls.length > 1" class="flex gap-2.5 overflow-x-auto pb-1">
            <button
              v-for="(url, idx) in galleryUrls"
              :key="url"
              type="button"
              class="h-16 w-20 shrink-0 overflow-hidden rounded-lg border-2 transition-all"
              :class="idx === activeImageIndex ? 'border-slate-900 ring-1 ring-slate-900' : 'border-slate-200 opacity-75 hover:opacity-100'"
              @click="activeImageIndex = idx"
            >
              <img :src="url" :alt="`${listing.title} 图 ${idx + 1}`" class="h-full w-full object-cover" />
            </button>
          </div>
        </div>
        <ProductArtwork v-else :kind="lot.artwork" :tone="lot.tone" :lot-no="lot.lotNo" large />

        <div class="rounded-2xl border border-slate-200/80 bg-white p-6">
          <div class="flex flex-wrap items-center gap-2">
            <StatusPill :text="channelLabel" :tone="channelTone" :dot="channel === 'auction'" />
            <StatusPill :text="statusText(listing.status)" :tone="listing.status === 'AUCTION_LIVE' ? 'success' : 'neutral'" />
            <span class="font-mono text-xs text-slate-400">{{ lot.category }} · {{ lot.condition }}</span>
          </div>
          <h1 class="mt-3 text-2xl font-bold tracking-tight text-slate-900">{{ listing.title }}</h1>
          <p class="mt-2 whitespace-pre-wrap text-sm leading-relaxed text-slate-600">{{ listing.description }}</p>

          <dl class="mt-6 grid gap-4 border-t border-slate-100 pt-5 sm:grid-cols-2">
            <div class="rounded-xl bg-slate-50 p-3.5">
              <dt class="text-[11px] font-semibold text-slate-400 uppercase">卖家已披露瑕疵</dt>
              <dd class="mt-1 text-xs leading-relaxed text-slate-800">{{ listing.defects || '卖家未填写额外瑕疵说明' }}</dd>
            </div>
            <div class="rounded-xl bg-slate-50 p-3.5">
              <dt class="text-[11px] font-semibold text-slate-400 uppercase">流拍降级策略</dt>
              <dd class="mt-1 text-xs leading-relaxed text-slate-800">
                {{ listing.autoDowngrade ? '已授权：流拍后自动进入 24h 秒杀 → 30d 商城' : '未授权：流拍后进入 24h 卖家人工决策期' }}
              </dd>
            </div>
          </dl>
        </div>

        <!-- Live Bid Timeline (Auction Mode) -->
        <section v-if="auction" class="overflow-hidden rounded-2xl border border-slate-200/80 bg-white">
          <div class="flex items-center justify-between border-b border-slate-100 px-6 py-4">
            <div class="flex items-center gap-2">
              <Gavel :size="16" class="text-slate-700" />
              <h2 class="text-sm font-bold text-slate-900">实时出价记录</h2>
              <span class="rounded-full bg-slate-100 px-2 py-0.5 font-mono text-[11px] font-semibold text-slate-700 tabular-nums">
                {{ auction.bidCount }} 次
              </span>
            </div>
            <span
              v-if="realtime.connected.value"
              class="inline-flex items-center gap-1.5 text-xs font-medium text-emerald-700"
            >
              <Radio :size="13" class="animate-pulse" /> 实时同步中
            </span>
            <span v-else-if="!auth.isAuthenticated" class="text-xs text-slate-400">
              登录后开启实时跳价推送
            </span>
            <span v-else class="inline-flex items-center gap-1 text-xs text-amber-600">
              <WifiOff :size="13" /> 连接同步中
            </span>
          </div>

          <div v-if="recentBids.length" class="divide-y divide-slate-100">
            <div
              v-for="(bid, idx) in recentBids"
              :key="bid.id"
              class="flex items-center justify-between px-6 py-3 text-xs"
              :class="idx === 0 ? 'bg-red-50/40' : ''"
            >
              <div class="flex items-center gap-3">
                <span
                  class="inline-flex h-5 w-5 items-center justify-center rounded-full font-mono text-[10px] font-bold"
                  :class="idx === 0 ? 'bg-red-600 text-white' : 'bg-slate-100 text-slate-500'"
                >
                  {{ idx + 1 }}
                </span>
                <div>
                  <span class="font-medium text-slate-900">{{ bid.bidderMask }}</span>
                  <span v-if="idx === 0" class="ml-2 rounded bg-red-100 px-1.5 py-0.5 text-[10px] font-semibold text-red-700">
                    当前领先
                  </span>
                </div>
              </div>
              <div class="text-right">
                <span class="block font-mono text-sm font-bold tabular-nums" :class="idx === 0 ? 'text-red-600' : 'text-slate-800'">
                  {{ formatMoney(bid.amount) }}
                </span>
                <span class="text-[11px] text-slate-400">{{ formatDateTime(bid.createdAt) }}</span>
              </div>
            </div>
          </div>
          <div v-else class="px-6 py-8 text-center text-xs text-slate-400">
            当前暂无出价，成为第一位出价者吧。
          </div>
        </section>
      </div>

      <!-- Right: Sticky Bidding / Purchase Console -->
      <aside class="lg:sticky lg:top-[84px] lg:col-span-5">
        <section class="rounded-2xl border border-slate-200 bg-white p-6 shadow-xs">
          <div class="flex items-center justify-between">
            <span class="text-xs font-medium text-slate-500">
              {{ channel === 'auction' ? '当前最高价' : channel === 'seckill' ? '24h 秒杀价' : '商城一口价' }}
            </span>
            <StatusPill
              v-if="isLeading"
              text="你当前领先"
              tone="success"
              dot
            />
            <StatusPill
              v-else
              :text="realtime.connected.value ? '实时同步' : '服务端定价'"
              :tone="realtime.connected.value ? 'success' : 'neutral'"
            />
          </div>

          <div
            :key="priceFlashKey"
            class="mt-2 rounded-lg px-1 py-1 font-mono text-4xl font-extrabold tracking-tight tabular-nums"
            :class="[
              channel === 'auction' ? 'text-red-600' : 'text-slate-900',
              priceFlashKey > 0 ? 'animate-price-pulse' : '',
            ]"
          >
            {{ formatMoney(currentPrice) }}
          </div>

          <div class="mt-4 flex items-center justify-between rounded-xl bg-slate-50 px-4 py-3">
            <span class="inline-flex items-center gap-1.5 text-xs font-medium text-slate-500">
              <Clock :size="14" /> {{ channel === 'auction' ? '距离截拍' : '渠道时效' }}
            </span>
            <CountdownText v-if="deadline" :deadline="deadline" large />
            <span v-else class="text-xs font-medium text-slate-600">以平台渠道状态为准</span>
          </div>

          <div
            v-if="extensionBanner"
            class="mt-3 flex items-center gap-2 rounded-xl border border-amber-200 bg-amber-50 px-3.5 py-2.5 text-xs font-medium text-amber-900"
          >
            <Zap :size="14" class="shrink-0 text-amber-600" />
            <span>{{ extensionBanner }}</span>
          </div>

          <!-- Auction Bid Controls -->
          <template v-if="channel === 'auction'">
            <div class="mt-5 space-y-3">
              <div class="flex items-center justify-between text-xs">
                <label class="font-semibold text-slate-700" for="bid-amount-input">你的出价金额</label>
                <span class="font-mono text-slate-500 tabular-nums">最低有效 {{ formatMoney(minimumNextBid) }}</span>
              </div>

              <div class="relative">
                <span class="pointer-events-none absolute top-1/2 left-3.5 -translate-y-1/2 font-mono text-base font-bold text-slate-400">¥</span>
                <input
                  id="bid-amount-input"
                  v-model="bidAmount"
                  inputmode="decimal"
                  class="h-12 w-full rounded-xl border border-slate-300 bg-white pr-4 pl-8 font-mono text-lg font-bold text-slate-900 tabular-nums outline-none transition-colors focus:border-red-600"
                />
              </div>

              <div class="grid grid-cols-3 gap-2">
                <button
                  v-for="opt in quickBidOptions"
                  :key="opt.label"
                  type="button"
                  class="rounded-lg border border-slate-200 bg-slate-50 px-2 py-1.5 text-center transition-colors hover:border-slate-900 hover:bg-white"
                  @click="bidAmount = opt.amount"
                >
                  <span class="block text-[10px] text-slate-500">{{ opt.label }}</span>
                  <span class="font-mono text-xs font-semibold text-slate-900 tabular-nums">{{ formatMoney(opt.amount) }}</span>
                </button>
              </div>

              <div class="flex items-center justify-between rounded-lg bg-slate-50 px-3.5 py-2 text-xs text-slate-600">
                <span>预计冻结保证金 (5% · ¥20~¥2000)</span>
                <strong class="font-mono text-slate-900 tabular-nums">{{ estimatedDeposit }}</strong>
              </div>

              <button
                type="button"
                :disabled="acting || !canBid"
                class="flex h-12 w-full items-center justify-center gap-2 rounded-xl bg-red-600 text-sm font-bold text-white transition-colors hover:bg-red-700 disabled:bg-slate-200 disabled:text-slate-400"
                @click="placeBid"
              >
                <Gavel :size="16" />
                {{ acting ? '提交出价中…' : canBid ? '确认出价并冻结保证金' : '当前场次不可出价' }}
              </button>
            </div>
          </template>

          <!-- Seckill / Shop Controls -->
          <template v-else>
            <dl class="mt-5 divide-y divide-slate-100 rounded-xl border border-slate-100 bg-slate-50/70 px-4 text-xs">
              <div class="flex justify-between py-2.5">
                <dt class="text-slate-500">单品库存</dt>
                <dd class="font-semibold text-slate-900">仅 1 件（单库存单元）</dd>
              </div>
              <div class="flex justify-between py-2.5">
                <dt class="text-slate-500">买家保证金</dt>
                <dd class="font-semibold text-emerald-700">{{ channel === 'seckill' ? '秒杀免保证金' : '钱包担保支付' }}</dd>
              </div>
              <div class="flex justify-between py-2.5">
                <dt class="text-slate-500">付款窗口</dt>
                <dd class="font-semibold text-slate-900">{{ channel === 'seckill' ? '下单后 15 分钟内' : '按订单截止时间' }}</dd>
              </div>
            </dl>
            <button
              type="button"
              :disabled="acting || !canPurchase"
              class="mt-5 flex h-12 w-full items-center justify-center gap-2 rounded-xl bg-slate-900 text-sm font-bold text-white transition-colors hover:bg-red-600 disabled:bg-slate-200 disabled:text-slate-400"
              @click="purchase"
            >
              {{ acting ? '正在锁单…' : canPurchase ? (channel === 'seckill' ? '立即抢购（锁单 15 分钟）' : '立即一口价购买') : '当前渠道不可购买' }}
            </button>
          </template>

          <div class="mt-5 space-y-2 border-t border-slate-100 pt-4 text-xs text-slate-500">
            <div class="flex items-start gap-2">
              <ShieldCheck :size="14" class="mt-0.5 shrink-0 text-emerald-600" />
              <span>出价由平台实时校验并防重复扣款；结拍前 2 分钟内出价自动触发防狙击延拍。</span>
            </div>
            <div class="flex items-start gap-2">
              <Bot :size="14" class="mt-0.5 shrink-0 text-slate-500" />
              <span>AI 仅提供规则解释与描述辅助，不参与出价、资金冻结与最终成交裁定。</span>
            </div>
          </div>
        </section>
      </aside>
    </div>
  </div>

  <EmptyState
    v-else
    :title="error ? '拍品信息读取失败' : '拍品不存在'"
    :description="error || '请确认链接地址是否正确，或返回拍场大厅重新浏览。'"
    :action-text="error ? '重试' : ''"
    @action="load"
  />
</template>
