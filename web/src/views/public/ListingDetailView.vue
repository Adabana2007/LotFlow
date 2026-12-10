<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  ArrowLeft,
  Clock,
  Gavel,
  MessagesSquare,
  ShieldCheck,
  Sparkles,
  Wallet,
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
import {
  calcSavedAmount,
  creditLevelText,
  formatDateTime,
  formatMoney,
  formatMoneyShort,
  statusText,
} from '@/utils/format'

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
const realtime = useRealtime()

const listingId = computed(() => String(route.params.id))
const lot = computed<MarketLot | null>(() =>
  listing.value ? listingToMarketLot(listing.value, auction.value, 0, channel.value) : null,
)
const galleryUrls = computed(() =>
  (lot.value?.imageUrls || []).filter((url) => !failedImages.value[url]),
)
const activeImageUrl = computed(() => galleryUrls.value[activeImageIndex.value] || galleryUrls.value[0] || null)
const channelLabel = computed(() => ({ auction: '实时拍卖', seckill: '24h 限时秒杀', shop: '一口价商城' })[channel.value])
const channelBackRoute = computed(() => ({ auction: '/auctions', seckill: '/seckill', shop: '/shop' })[channel.value])
const channelTone = computed(() => ({ auction: 'auction', seckill: 'seckill', shop: 'shop' } as const)[channel.value])
const currentPrice = computed(() => lot.value?.price || listing.value?.startPrice || '0.00')
const savedAmount = computed(() =>
  channel.value === 'auction' ? 0 : calcSavedAmount(listing.value?.startPrice, currentPrice.value),
)
const deadline = computed(() => auction.value?.endTime || null)
const canBid = computed(() => channel.value === 'auction' && listing.value?.status === 'AUCTION_LIVE' && Boolean(auction.value))
const canPurchase = computed(() => listing.value?.status === channel.value.toUpperCase())
const isOwnListing = computed(() => Boolean(auth.user?.id && listing.value?.sellerId === auth.user.id))
const isLeading = computed(() => Boolean(auth.user?.id && auction.value?.highestBidderId === auth.user.id))
const canPlaceBidNow = computed(() => canBid.value && !isLeading.value && !isOwnListing.value)
const sellerName = computed(() => listing.value?.sellerName || '实名卖家')
const sellerCreditLabel = computed(() => creditLevelText(listing.value?.sellerCreditScore))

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
  // 与后端 Money.buyerDeposit 一致：出价 5% 向上取整至元，下限 ¥20、上限 ¥2000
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
      extensionBanner.value = `触发防抢拍延拍，截拍时间已自动顺延至 ${formatDateTime(payload.endTime)}`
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
  if (isLeading.value) {
    ElMessage.info('你已是当前最高出价，无需重复加价')
    return
  }
  if (isOwnListing.value) {
    ElMessage.warning('不能参与竞拍自己发布的商品')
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
    ElMessage.success('出价成功，对应保证金已冻结')
  } catch (cause) {
    ElMessage.error(errorMessage(cause))
  } finally {
    acting.value = false
  }
}

async function purchase(): Promise<void> {
  if (!requireLogin() || acting.value) return
  if (!canPurchase.value) {
    ElMessage.warning(`当前物品不在${channelLabel.value}可售状态`)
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
    ElMessage.success('下单成功，已为你锁定商品，请及时完成付款')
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
    ElMessage.info('这是你发布的物品，无需向自己发私信')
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

watch(
  () => route.params.id,
  () => {
    activeImageIndex.value = 0
    failedImages.value = {}
    void load()
  },
)
onMounted(load)
</script>

<template>
  <div v-if="loading" class="grid gap-8 lg:grid-cols-12">
    <div class="h-96 animate-pulse rounded-2xl border border-slate-200 bg-white lg:col-span-7" />
    <div class="h-96 animate-pulse rounded-2xl border border-slate-200 bg-white lg:col-span-5" />
  </div>

  <div v-else-if="lot && listing" class="space-y-6">
    <!-- 顶部面包屑 -->
    <div class="flex flex-wrap items-center justify-between gap-3">
      <RouterLink
        :to="channelBackRoute"
        class="inline-flex items-center gap-1.5 text-xs font-medium text-slate-500 transition-colors hover:text-slate-900"
      >
        <ArrowLeft :size="14" /> 返回{{ channelLabel }}
      </RouterLink>

      <RouterLink
        :to="{ path: '/assistant', query: { prompt: `帮我看看「${listing.title}」现在的价格 ${formatMoneyShort(currentPrice)} 是否合理，以及参与交易的保证金和售后规则` } }"
        class="inline-flex items-center gap-1.5 rounded-full border border-slate-200 bg-white px-3.5 py-1.5 text-xs font-semibold text-slate-700 transition-colors hover:border-slate-900"
      >
        <Sparkles :size="13" class="text-red-600" /> 问问 AI 顾问
      </RouterLink>
    </div>

    <div class="grid items-start gap-8 lg:grid-cols-12">
      <!-- 左侧：高清实拍图 + 物品详情 + 出价记录 -->
      <div class="space-y-6 lg:col-span-7">
        <div v-if="activeImageUrl" class="space-y-3">
          <div class="relative aspect-[4/3] w-full overflow-hidden rounded-2xl border border-slate-200/80 bg-slate-100">
            <img
              :src="activeImageUrl"
              :alt="listing.title"
              class="h-full w-full object-cover"
              @error="failedImages = { ...failedImages, [activeImageUrl]: true }"
            />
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

        <!-- 物品描述与细节说明 -->
        <div class="rounded-2xl border border-slate-200/80 bg-white p-6">
          <div class="flex flex-wrap items-center gap-2">
            <StatusPill :text="channelLabel" :tone="channelTone" :dot="channel === 'auction'" />
            <span class="rounded-full bg-slate-100 px-2.5 py-0.5 text-xs font-medium text-slate-600">
              {{ lot.category }}
            </span>
            <span class="rounded-full bg-slate-100 px-2.5 py-0.5 text-xs font-medium text-slate-600">
              {{ lot.condition }}
            </span>
          </div>
          <h1 class="mt-3 text-2xl font-extrabold tracking-tight text-slate-950">{{ listing.title }}</h1>
          <p class="mt-2.5 whitespace-pre-wrap text-sm leading-relaxed text-slate-600">{{ listing.description }}</p>

          <dl class="mt-6 grid gap-4 border-t border-slate-100 pt-5 sm:grid-cols-2">
            <div class="rounded-xl bg-slate-50 p-4">
              <dt class="text-xs font-bold text-slate-700">成色与细节说明</dt>
              <dd class="mt-1 text-xs leading-relaxed text-slate-600">
                {{ listing.defects || '外观功能正常，卖家未补充额外瑕疵说明。' }}
              </dd>
            </div>
            <div class="rounded-xl bg-slate-50 p-4">
              <dt class="text-xs font-bold text-slate-700">后续售卖安排</dt>
              <dd class="mt-1 text-xs leading-relaxed text-slate-600">
                <template v-if="listing.autoDowngrade && listing.seckillPrice">
                  如本场未拍出，将自动以 {{ formatMoneyShort(listing.seckillPrice) }} 开启 24 小时限时秒杀，随后转入一口价商城。
                </template>
                <template v-else-if="listing.autoDowngrade">
                  如本场未拍出，将自动转入 24 小时限时秒杀与一口价商城继续出售。
                </template>
                <template v-else>
                  如本场未拍出，由卖家自行决定后续转售方式或下架。
                </template>
              </dd>
            </div>
          </dl>
        </div>

        <!-- 实时出价记录（拍卖模式） -->
        <section v-if="auction" class="overflow-hidden rounded-2xl border border-slate-200/80 bg-white">
          <div class="flex items-center justify-between border-b border-slate-100 px-6 py-4">
            <div class="flex items-center gap-2">
              <Gavel :size="16" class="text-slate-700" />
              <h2 class="text-sm font-bold text-slate-900">出价记录</h2>
              <span class="rounded-full bg-slate-100 px-2 py-0.5 font-mono text-[11px] font-semibold text-slate-700 tabular-nums">
                {{ auction.bidCount }} 次
              </span>
            </div>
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
            还没有人出价，快来抢先出第一口价吧。
          </div>
        </section>
      </div>

      <!-- 右侧：价格操作区 + 卖家信息卡 -->
      <aside class="space-y-4 lg:sticky lg:top-[84px] lg:col-span-5">
        <section class="rounded-2xl border border-slate-200/90 bg-white p-6 shadow-xs">
          <div class="flex items-center justify-between">
            <span class="text-xs font-semibold text-slate-500">
              {{ channel === 'auction' ? '当前最高价' : channel === 'seckill' ? '24h 限时秒杀价' : '商城一口价' }}
            </span>
            <StatusPill
              v-if="isLeading"
              text="你当前领先"
              tone="success"
              dot
            />
            <StatusPill
              v-else
              :text="statusText(listing.status)"
              :tone="channelTone"
            />
          </div>

          <div
            :key="priceFlashKey"
            class="mt-2 flex items-baseline gap-2.5 rounded-lg py-1"
            :class="priceFlashKey > 0 ? 'animate-price-pulse' : ''"
          >
            <strong
              class="font-mono text-4xl font-extrabold tracking-tight tabular-nums"
              :class="channel === 'shop' ? 'text-slate-950' : 'text-red-600'"
            >
              {{ formatMoneyShort(currentPrice) }}
            </strong>
            <span
              v-if="savedAmount > 0"
              class="font-mono text-sm text-slate-400 line-through tabular-nums"
            >
              {{ formatMoneyShort(listing.startPrice) }}
            </span>
            <span
              v-if="savedAmount > 0"
              class="rounded-full bg-amber-100 px-2.5 py-0.5 text-xs font-bold text-amber-700"
            >
              省 ¥{{ Math.round(savedAmount) }}
            </span>
          </div>

          <div v-if="deadline" class="mt-4 flex items-center justify-between rounded-xl bg-slate-50 px-4 py-3">
            <span class="inline-flex items-center gap-1.5 text-xs font-medium text-slate-500">
              <Clock :size="14" /> 距离截拍
            </span>
            <CountdownText :deadline="deadline" large />
          </div>

          <div
            v-if="extensionBanner"
            class="mt-3 flex items-center gap-2 rounded-xl border border-amber-200 bg-amber-50 px-3.5 py-2.5 text-xs font-medium text-amber-900"
          >
            <Zap :size="14" class="shrink-0 text-amber-600" />
            <span>{{ extensionBanner }}</span>
          </div>

          <!-- 拍卖出价操作 -->
          <template v-if="channel === 'auction'">
            <div class="mt-5 space-y-3">
              <div class="flex items-center justify-between text-xs">
                <label class="font-semibold text-slate-700" for="bid-amount-input">输入你的出价</label>
                <span class="font-mono text-slate-500 tabular-nums">最低需出 {{ formatMoneyShort(minimumNextBid) }}</span>
              </div>

              <div class="relative">
                <span class="pointer-events-none absolute top-1/2 left-3.5 -translate-y-1/2 font-mono text-base font-bold text-slate-400">¥</span>
                <input
                  id="bid-amount-input"
                  v-model="bidAmount"
                  inputmode="decimal"
                  :disabled="!canPlaceBidNow"
                  class="h-12 w-full rounded-xl border border-slate-300 bg-white pr-4 pl-8 font-mono text-lg font-bold text-slate-900 tabular-nums outline-none transition-colors focus:border-red-600 disabled:cursor-not-allowed disabled:bg-slate-50 disabled:text-slate-400"
                />
              </div>

              <div class="grid grid-cols-3 gap-2">
                <button
                  v-for="opt in quickBidOptions"
                  :key="opt.label"
                  type="button"
                  :disabled="!canPlaceBidNow"
                  class="rounded-xl border border-slate-200 bg-slate-50 px-2 py-2 text-center transition-colors hover:border-slate-900 hover:bg-white disabled:cursor-not-allowed disabled:opacity-50 disabled:hover:border-slate-200"
                  @click="bidAmount = opt.amount"
                >
                  <span class="block text-[10px] text-slate-500">{{ opt.label }}</span>
                  <span class="font-mono text-xs font-bold text-slate-900 tabular-nums">{{ formatMoneyShort(opt.amount) }}</span>
                </button>
              </div>

              <div class="flex items-center justify-between rounded-xl bg-slate-50 px-3.5 py-2.5 text-xs text-slate-600">
                <span>需冻结保证金（未拍中自动退还）</span>
                <strong class="font-mono text-slate-900 tabular-nums">{{ estimatedDeposit }}</strong>
              </div>

              <button
                type="button"
                :disabled="acting || !canPlaceBidNow"
                class="flex h-12 w-full items-center justify-center gap-2 rounded-full text-sm font-bold transition-colors"
                :class="
                  isLeading
                    ? 'bg-emerald-50 text-emerald-700 ring-1 ring-emerald-200'
                    : 'bg-red-600 text-white hover:bg-red-700 disabled:bg-slate-200 disabled:text-slate-400'
                "
                @click="placeBid"
              >
                <Gavel :size="16" />
                {{
                  acting
                    ? '出价提交中…'
                    : isLeading
                      ? '你已是当前最高出价，等待其他买家出价'
                      : isOwnListing
                        ? '这是你发布的商品'
                        : canBid
                          ? '立即出价'
                          : '当前暂不可出价'
                }}
              </button>
            </div>
          </template>

          <!-- 秒杀 / 一口价商城操作 -->
          <template v-else>
            <dl class="mt-5 divide-y divide-slate-100 rounded-xl border border-slate-100 bg-slate-50/70 px-4 text-xs">
              <div class="flex justify-between py-2.5">
                <dt class="text-slate-500">库存状态</dt>
                <dd class="font-semibold text-slate-900">现货 1 件</dd>
              </div>
              <div class="flex justify-between py-2.5">
                <dt class="text-slate-500">保证金要求</dt>
                <dd class="font-semibold text-emerald-700">{{ channel === 'seckill' ? '免保证金' : '无需保证金' }}</dd>
              </div>
              <div class="flex justify-between py-2.5">
                <dt class="text-slate-500">付款时限</dt>
                <dd class="font-semibold text-slate-900">{{ channel === 'seckill' ? '下单后 15 分钟内完成支付' : '下单后按页面提示支付' }}</dd>
              </div>
            </dl>
            <button
              type="button"
              :disabled="acting || !canPurchase"
              class="mt-5 flex h-12 w-full items-center justify-center gap-2 rounded-full bg-slate-950 text-sm font-bold text-white transition-colors hover:bg-red-600 disabled:bg-slate-200 disabled:text-slate-400"
              @click="purchase"
            >
              {{ acting ? '正在下单…' : canPurchase ? (channel === 'seckill' ? '立即抢购' : '立即购买') : '当前暂不可购买' }}
            </button>
          </template>

          <!-- 交易保障 -->
          <div class="mt-5 space-y-2.5 border-t border-slate-100 pt-4 text-xs text-slate-500">
            <div class="flex items-center gap-2">
              <ShieldCheck :size="14" class="shrink-0 text-emerald-600" />
              <span>平台担保交易，确认收货无误后才向卖家结算货款</span>
            </div>
            <div class="flex items-center gap-2">
              <Wallet :size="14" class="shrink-0 text-slate-500" />
              <span>{{ channel === 'auction' ? '出价被超越或未拍中时，保证金即时退回账户余额' : '如遇货不对板，可在收货确认前申请平台介入' }}</span>
            </div>
          </div>
        </section>

        <!-- 卖家名片卡 -->
        <section class="flex items-center justify-between gap-4 rounded-2xl border border-slate-200/80 bg-white p-5">
          <div class="flex min-w-0 items-center gap-3">
            <div class="flex h-11 w-11 shrink-0 items-center justify-center rounded-full bg-slate-900 text-sm font-bold text-white">
              {{ sellerName.slice(0, 1) }}
            </div>
            <div class="min-w-0">
              <p class="truncate text-sm font-bold text-slate-900">{{ sellerName }}</p>
              <div class="mt-0.5 flex items-center gap-2 text-xs">
                <span class="inline-flex items-center gap-1 font-semibold text-emerald-700">
                  <ShieldCheck :size="12" /> {{ sellerCreditLabel }}
                </span>
                <span v-if="listing.sellerCreditScore" class="text-slate-400">
                  信用分 {{ listing.sellerCreditScore }}
                </span>
              </div>
            </div>
          </div>
          <button
            type="button"
            class="inline-flex shrink-0 items-center gap-1.5 rounded-full border border-slate-300 bg-white px-4 py-2 text-xs font-semibold text-slate-800 transition-colors hover:border-slate-900 hover:bg-slate-50"
            @click="openConversation"
          >
            <MessagesSquare :size="13" /> 私信卖家
          </button>
        </section>
      </aside>
    </div>
  </div>

  <EmptyState
    v-else
    :title="error ? '商品信息加载失败' : '商品不存在或已下架'"
    :description="error || '请确认链接地址是否正确，或返回首页逛逛其他好物。'"
    :action-text="error ? '重试' : ''"
    @action="load"
  />
</template>
