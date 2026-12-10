<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import {
  ArrowRight,
  ChevronLeft,
  ChevronRight,
  Clock,
  Gavel,
  Plus,
  ShieldCheck,
  Sparkles,
  Store,
  Verified,
  Wallet,
  Zap,
} from 'lucide-vue-next'
import LotCard from '@/components/LotCard.vue'
import CountdownText from '@/components/CountdownText.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type { AuctionVO, CursorPage, ListingVO } from '@/types/api'
import type { MarketLot } from '@/types/catalog'
import { listingToMarketLot } from '@/utils/catalog'
import { calcSavedAmount, formatMoneyShort } from '@/utils/format'

const loading = ref(true)
const error = ref('')
const auctionLots = ref<MarketLot[]>([])
const seckillLots = ref<MarketLot[]>([])
const shopLots = ref<MarketLot[]>([])

const activeSlide = ref(0)
const auctionTab = ref<'ending' | 'hot' | 'latest'>('ending')
let slideTimer: number | null = null

const heroSlides = computed(() => {
  const sorted = [...auctionLots.value].sort((a, b) => {
    const tA = a.endsAt ? new Date(a.endsAt).getTime() : Number.MAX_SAFE_INTEGER
    const tB = b.endsAt ? new Date(b.endsAt).getTime() : Number.MAX_SAFE_INTEGER
    return tA - tB
  })
  return sorted.slice(0, 3)
})

const currentHero = computed(() => heroSlides.value[activeSlide.value] || heroSlides.value[0] || null)

const flashSpotlight = computed(() => seckillLots.value.slice(0, 2))

const displayedAuctionLots = computed(() => {
  const list = [...auctionLots.value]
  if (auctionTab.value === 'ending') {
    list.sort((a, b) => {
      const tA = a.endsAt ? new Date(a.endsAt).getTime() : Number.MAX_SAFE_INTEGER
      const tB = b.endsAt ? new Date(b.endsAt).getTime() : Number.MAX_SAFE_INTEGER
      return tA - tB
    })
  } else if (auctionTab.value === 'hot') {
    list.sort((a, b) => (b.bidCount ?? 0) - (a.bidCount ?? 0))
  }
  return list.slice(0, 4)
})

const trustHighlights = [
  {
    icon: Verified,
    title: '实拍核验上架',
    desc: '商品图片与成色描述审核后上架，透明放心选',
  },
  {
    icon: ShieldCheck,
    title: '平台担保交易',
    desc: '货款由平台托管，确认收货无误后结算给卖家',
  },
  {
    icon: Wallet,
    title: '未拍中保证金秒退',
    desc: '出价被超越后保证金自动解冻退回可用余额',
  },
  {
    icon: Sparkles,
    title: 'AI 估价与顾问',
    desc: '辅助撰写出售文案、参考定价与解答交易疑问',
  },
]

function nextSlide(): void {
  if (heroSlides.value.length <= 1) return
  activeSlide.value = (activeSlide.value + 1) % heroSlides.value.length
}

function prevSlide(): void {
  if (heroSlides.value.length <= 1) return
  activeSlide.value = (activeSlide.value - 1 + heroSlides.value.length) % heroSlides.value.length
}

function startCarousel(): void {
  stopCarousel()
  slideTimer = window.setInterval(nextSlide, 6000)
}

function stopCarousel(): void {
  if (slideTimer !== null) {
    window.clearInterval(slideTimer)
    slideTimer = null
  }
}

async function load(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const [auctionPage, listingPage] = await Promise.all([
      apiRequest<CursorPage<AuctionVO>>('/auctions?limit=24').catch(() => ({ items: [], nextCursor: null })),
      apiRequest<CursorPage<ListingVO>>('/listings?limit=60').catch(() => ({ items: [], nextCursor: null })),
    ])

    const listingById = new Map(listingPage.items.map((item) => [item.id, item]))
    auctionLots.value = auctionPage.items
      .filter((auction) => auction.status === 'LIVE')
      .flatMap((auction, index) => {
        const listing = listingById.get(auction.listingId)
        return listing && listing.status === 'AUCTION_LIVE'
          ? [listingToMarketLot(listing, auction, index, 'auction')]
          : []
      })

    seckillLots.value = listingPage.items
      .filter((item) => item.status === 'SECKILL')
      .map((item, index) => listingToMarketLot(item, null, index, 'seckill'))

    shopLots.value = listingPage.items
      .filter((item) => item.status === 'SHOP')
      .map((item, index) => listingToMarketLot(item, null, index, 'shop'))

    activeSlide.value = 0
  } catch (cause) {
    error.value = errorMessage(cause)
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  void load()
  startCarousel()
})

onBeforeUnmount(stopCarousel)
</script>

<template>
  <div class="space-y-12">
    <!-- 顶部 Bento 焦点橱窗 -->
    <section class="grid gap-5 lg:grid-cols-12">
      <!-- 左侧 7 列：即将截拍轮播大图 -->
      <div
        class="relative flex min-h-[380px] flex-col overflow-hidden rounded-3xl bg-slate-900 text-white lg:col-span-7 lg:min-h-[430px]"
        @mouseenter="stopCarousel"
        @mouseleave="startCarousel"
      >
        <div v-if="loading" class="h-full w-full animate-pulse bg-slate-200" />

        <template v-else-if="currentHero">
          <img
            v-if="currentHero.coverImageUrl"
            :src="currentHero.coverImageUrl"
            :alt="currentHero.title"
            class="absolute inset-0 h-full w-full object-cover transition-all duration-700"
          />
          <div class="absolute inset-0 bg-gradient-to-t from-slate-950/90 via-slate-950/35 to-slate-950/20" />

          <!-- 顶部状态条 -->
          <div class="relative z-10 flex items-center justify-between p-5 sm:p-6">
            <div class="flex items-center gap-2">
              <span class="inline-flex items-center gap-1.5 rounded-full bg-red-600 px-3 py-1 text-xs font-semibold text-white">
                <span class="h-1.5 w-1.5 animate-pulse rounded-full bg-white" />
                正在热拍
              </span>
              <span class="rounded-full bg-black/45 px-3 py-1 text-xs font-medium text-white/90 backdrop-blur-sm">
                {{ currentHero.category }} · {{ currentHero.condition }}
              </span>
            </div>

            <div v-if="heroSlides.length > 1" class="flex items-center gap-1.5">
              <button
                type="button"
                class="flex h-8 w-8 items-center justify-center rounded-full bg-black/40 text-white backdrop-blur-sm transition-colors hover:bg-black/65"
                aria-label="上一件拍品"
                @click="prevSlide"
              >
                <ChevronLeft :size="16" />
              </button>
              <button
                type="button"
                class="flex h-8 w-8 items-center justify-center rounded-full bg-black/40 text-white backdrop-blur-sm transition-colors hover:bg-black/65"
                aria-label="下一件拍品"
                @click="nextSlide"
              >
                <ChevronRight :size="16" />
              </button>
            </div>
          </div>

          <!-- 底部商品信息与出价入口 -->
          <div class="relative z-10 mt-auto p-5 sm:p-7">
            <h1 class="max-w-xl text-2xl leading-snug font-extrabold tracking-tight text-white sm:text-3xl">
              {{ currentHero.title }}
            </h1>
            <p class="mt-1.5 line-clamp-1 max-w-lg text-xs text-slate-200/90 sm:text-sm">
              {{ currentHero.subtitle }}
            </p>

            <div class="mt-5 flex flex-wrap items-end justify-between gap-4">
              <div class="flex flex-wrap items-end gap-5">
                <div>
                  <span class="block text-[11px] text-slate-300">当前最高价</span>
                  <strong class="font-mono text-3xl font-extrabold text-white tabular-nums">
                    {{ formatMoneyShort(currentHero.price) }}
                  </strong>
                </div>
                <div class="pb-1 text-xs text-slate-200">
                  <span class="inline-flex items-center gap-1">
                    <Gavel :size="13" /> {{ currentHero.bidCount ?? 0 }} 次出价
                  </span>
                </div>
                <div v-if="currentHero.endsAt" class="pb-1">
                  <span class="inline-flex items-center gap-1 rounded-lg bg-white/15 px-2.5 py-1 text-xs font-medium text-white backdrop-blur-sm">
                    <Clock :size="12" />
                    <CountdownText :deadline="currentHero.endsAt" />
                  </span>
                </div>
              </div>

              <RouterLink
                :to="`/listings/${currentHero.id}?channel=auction${currentHero.auctionId ? `&auctionId=${currentHero.auctionId}` : ''}`"
                class="inline-flex items-center gap-1.5 rounded-full bg-red-600 px-5 py-2.5 text-sm font-bold text-white shadow-sm transition-colors hover:bg-red-500"
              >
                立即出价 <ArrowRight :size="15" />
              </RouterLink>
            </div>

            <!-- 轮播指示器 -->
            <div v-if="heroSlides.length > 1" class="mt-4 flex items-center gap-1.5">
              <button
                v-for="(slide, idx) in heroSlides"
                :key="slide.id"
                type="button"
                class="h-1.5 rounded-full transition-all"
                :class="idx === activeSlide ? 'w-7 bg-white' : 'w-2 bg-white/40 hover:bg-white/70'"
                :aria-label="`切换到第 ${idx + 1} 件拍品`"
                @click="activeSlide = idx"
              />
            </div>
          </div>
        </template>

        <div v-else class="flex h-full flex-col items-start justify-center p-8">
          <span class="rounded-full bg-white/15 px-3 py-1 text-xs font-semibold text-white">LotFlow 实时竞拍</span>
          <h1 class="mt-4 text-3xl font-extrabold tracking-tight">发现值得竞价的心动好物</h1>
          <p class="mt-2 max-w-md text-sm text-slate-300">涵盖手机电脑、数码影音、潮玩卡牌、腕表配饰与艺术藏品，透明竞价，平台担保。</p>
          <RouterLink
            to="/auctions"
            class="mt-6 inline-flex items-center gap-2 rounded-full bg-white px-5 py-2.5 text-sm font-bold text-slate-900 hover:bg-slate-100"
          >
            浏览拍场 <ArrowRight :size="15" />
          </RouterLink>
        </div>
      </div>

      <!-- 右侧 5 列：上 24h 秒杀速递 + 下 卖家高价出售主张卡 -->
      <div class="flex flex-col gap-5 lg:col-span-5">
        <!-- 上半：24h 限时秒杀精选 -->
        <div class="flex flex-1 flex-col rounded-3xl border border-slate-200/80 bg-white p-5">
          <div class="flex items-center justify-between">
            <div class="flex items-center gap-2">
              <span class="flex h-7 w-7 items-center justify-center rounded-lg bg-amber-100 text-amber-600">
                <Zap :size="15" />
              </span>
              <div>
                <h2 class="text-sm font-bold text-slate-900">24h 限时秒杀</h2>
                <p class="text-[11px] text-slate-500">限时特惠直降 · 免保证金下单锁单</p>
              </div>
            </div>
            <RouterLink
              to="/seckill"
              class="inline-flex items-center gap-0.5 text-xs font-semibold text-slate-600 transition-colors hover:text-red-600"
            >
              全部 <ArrowRight :size="13" />
            </RouterLink>
          </div>

          <div v-if="loading" class="mt-4 grid grid-cols-2 gap-3">
            <div class="h-32 animate-pulse rounded-2xl bg-slate-100" />
            <div class="h-32 animate-pulse rounded-2xl bg-slate-100" />
          </div>

          <div v-else-if="flashSpotlight.length" class="mt-4 grid flex-1 grid-cols-2 gap-3">
            <RouterLink
              v-for="item in flashSpotlight"
              :key="item.id"
              :to="`/listings/${item.id}?channel=seckill`"
              class="group flex flex-col overflow-hidden rounded-2xl border border-slate-100 bg-slate-50/70 p-2.5 transition-all hover:border-amber-300 hover:bg-white"
            >
              <div class="relative aspect-[4/3] w-full overflow-hidden rounded-xl bg-slate-200">
                <img
                  v-if="item.coverImageUrl"
                  :src="item.coverImageUrl"
                  :alt="item.title"
                  class="h-full w-full object-cover transition-transform duration-300 group-hover:scale-105"
                />
                <span
                  v-if="calcSavedAmount(item.startPrice, item.price) > 0"
                  class="absolute bottom-1.5 left-1.5 rounded-md bg-amber-500 px-1.5 py-0.5 text-[10px] font-bold text-white"
                >
                  省 ¥{{ Math.round(calcSavedAmount(item.startPrice, item.price)) }}
                </span>
              </div>
              <p class="mt-2 line-clamp-1 text-xs font-semibold text-slate-900 group-hover:text-red-600">
                {{ item.title }}
              </p>
              <div class="mt-1 flex items-baseline gap-1.5">
                <strong class="font-mono text-sm font-extrabold text-red-600 tabular-nums">
                  {{ formatMoneyShort(item.price) }}
                </strong>
                <span
                  v-if="calcSavedAmount(item.startPrice, item.price) > 0"
                  class="font-mono text-[10px] text-slate-400 line-through tabular-nums"
                >
                  {{ formatMoneyShort(item.startPrice) }}
                </span>
              </div>
            </RouterLink>
          </div>

          <div v-else class="mt-4 flex flex-1 items-center justify-center rounded-2xl bg-slate-50 p-6 text-xs text-slate-400">
            暂无秒杀特惠，稍后再来看看
          </div>
        </div>

        <!-- 下半：卖家利益最大化价值卡 -->
        <div class="rounded-3xl bg-slate-950 p-6 text-white">
          <h2 class="text-lg font-extrabold tracking-tight">让每一件好物，卖出理想最高价</h2>
          <p class="mt-1.5 text-xs leading-relaxed text-slate-300">
            先公开拍卖冲高溢价，未拍出自动衔接 24h 限时秒杀与一口价商城，高效省心变现。
          </p>
          <div class="mt-4 flex flex-wrap items-center gap-2.5">
            <RouterLink
              to="/workspace/publish"
              class="inline-flex items-center gap-1.5 rounded-full bg-white px-4 py-2 text-xs font-bold text-slate-950 transition-colors hover:bg-slate-100"
            >
              <Plus :size="14" /> 发布我的物品
            </RouterLink>
            <RouterLink
              to="/assistant"
              class="inline-flex items-center gap-1.5 rounded-full border border-white/25 bg-white/10 px-4 py-2 text-xs font-semibold text-white transition-colors hover:bg-white/20"
            >
              <Sparkles :size="13" class="text-amber-300" /> AI 帮我估价
            </RouterLink>
          </div>
        </div>
      </div>
    </section>

    <!-- 楼层一：正在热拍 -->
    <section>
      <div class="mb-5 flex flex-wrap items-end justify-between gap-4">
        <div class="flex flex-wrap items-center gap-4">
          <div class="flex items-center gap-2">
            <span class="flex h-8 w-8 items-center justify-center rounded-xl bg-red-50 text-red-600">
              <Gavel :size="17" />
            </span>
            <div>
              <h2 class="text-xl font-extrabold tracking-tight text-slate-950">正在热拍</h2>
              <p class="text-xs text-slate-500">透明竞价，出局保证金自动退回</p>
            </div>
          </div>

          <div class="inline-flex rounded-full border border-slate-200 bg-white p-0.5 text-xs">
            <button
              type="button"
              class="rounded-full px-3 py-1 font-semibold transition-colors"
              :class="auctionTab === 'ending' ? 'bg-slate-900 text-white' : 'text-slate-600 hover:text-slate-950'"
              @click="auctionTab = 'ending'"
            >
              即将截拍
            </button>
            <button
              type="button"
              class="rounded-full px-3 py-1 font-semibold transition-colors"
              :class="auctionTab === 'hot' ? 'bg-slate-900 text-white' : 'text-slate-600 hover:text-slate-950'"
              @click="auctionTab = 'hot'"
            >
              热门竞价
            </button>
            <button
              type="button"
              class="rounded-full px-3 py-1 font-semibold transition-colors"
              :class="auctionTab === 'latest' ? 'bg-slate-900 text-white' : 'text-slate-600 hover:text-slate-950'"
              @click="auctionTab = 'latest'"
            >
              精选拍品
            </button>
          </div>
        </div>

        <RouterLink
          to="/auctions"
          class="inline-flex items-center gap-1 text-xs font-semibold text-slate-700 transition-colors hover:text-red-600"
        >
          全部拍场 <ArrowRight :size="14" />
        </RouterLink>
      </div>

      <div v-if="loading" class="grid gap-5 sm:grid-cols-2 lg:grid-cols-4">
        <div v-for="n in 4" :key="n" class="h-80 animate-pulse rounded-2xl border border-slate-200 bg-white p-4" />
      </div>

      <div v-else-if="displayedAuctionLots.length" class="grid gap-5 sm:grid-cols-2 lg:grid-cols-4">
        <LotCard v-for="lot in displayedAuctionLots" :key="lot.id" :lot="lot" compact />
      </div>

      <EmptyState
        v-else
        :title="error ? '暂时无法加载拍场商品' : '暂无进行中的拍卖'"
        :description="error || '点击右上角「我要出售」即可发布第一件商品开启竞拍。'"
        :action-text="error ? '重试加载' : ''"
        @action="load"
      />
    </section>

    <!-- 楼层二：24h 限时秒杀 -->
    <section v-if="loading || seckillLots.length">
      <div class="mb-5 flex items-end justify-between gap-4">
        <div class="flex items-center gap-2">
          <span class="flex h-8 w-8 items-center justify-center rounded-xl bg-amber-50 text-amber-600">
            <Zap :size="17" />
          </span>
          <div>
            <h2 class="text-xl font-extrabold tracking-tight text-slate-950">24h 限时秒杀</h2>
            <p class="text-xs text-slate-500">精选直降捡漏，免保证金，下单锁单 15 分钟</p>
          </div>
        </div>
        <RouterLink
          to="/seckill"
          class="inline-flex items-center gap-1 text-xs font-semibold text-slate-700 transition-colors hover:text-red-600"
        >
          全部秒杀 <ArrowRight :size="14" />
        </RouterLink>
      </div>

      <div v-if="loading" class="grid gap-5 sm:grid-cols-2 lg:grid-cols-4">
        <div v-for="n in 4" :key="n" class="h-80 animate-pulse rounded-2xl border border-slate-200 bg-white p-4" />
      </div>

      <div v-else class="grid gap-5 sm:grid-cols-2 lg:grid-cols-4">
        <LotCard v-for="lot in seckillLots.slice(0, 4)" :key="lot.id" :lot="lot" compact />
      </div>
    </section>

    <!-- 楼层三：精选一口价商城 -->
    <section v-if="loading || shopLots.length">
      <div class="mb-5 flex items-end justify-between gap-4">
        <div class="flex items-center gap-2">
          <span class="flex h-8 w-8 items-center justify-center rounded-xl bg-slate-100 text-slate-800">
            <Store :size="17" />
          </span>
          <div>
            <h2 class="text-xl font-extrabold tracking-tight text-slate-950">精选一口价商城</h2>
            <p class="text-xs text-slate-500">明码标价直接入手，无需等待截拍</p>
          </div>
        </div>
        <RouterLink
          to="/shop"
          class="inline-flex items-center gap-1 text-xs font-semibold text-slate-700 transition-colors hover:text-red-600"
        >
          逛全部商城 <ArrowRight :size="14" />
        </RouterLink>
      </div>

      <div v-if="loading" class="grid gap-5 sm:grid-cols-2 lg:grid-cols-4">
        <div v-for="n in 4" :key="n" class="h-80 animate-pulse rounded-2xl border border-slate-200 bg-white p-4" />
      </div>

      <div v-else class="grid gap-5 sm:grid-cols-2 lg:grid-cols-4">
        <LotCard v-for="lot in shopLots.slice(0, 4)" :key="lot.id" :lot="lot" compact />
      </div>
    </section>

    <!-- 底部平台保障条 -->
    <section class="grid gap-4 rounded-2xl border border-slate-200/80 bg-white p-6 sm:grid-cols-2 lg:grid-cols-4">
      <div v-for="item in trustHighlights" :key="item.title" class="flex items-start gap-3">
        <span class="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-slate-100 text-slate-800">
          <component :is="item.icon" :size="18" />
        </span>
        <div>
          <h3 class="text-xs font-bold text-slate-900">{{ item.title }}</h3>
          <p class="mt-0.5 text-[11px] leading-relaxed text-slate-500">{{ item.desc }}</p>
        </div>
      </div>
    </section>
  </div>
</template>
