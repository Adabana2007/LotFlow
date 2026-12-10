<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { ArrowRight, Bot, Gavel, ShieldCheck, Sparkles, Store, Zap } from 'lucide-vue-next'
import ChannelPath from '@/components/ChannelPath.vue'
import LotCard from '@/components/LotCard.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type { AuctionVO, CursorPage, ListingVO } from '@/types/api'
import type { MarketLot } from '@/types/catalog'
import { listingToMarketLot } from '@/utils/catalog'

const loading = ref(true)
const error = ref('')
const auctions = ref<AuctionVO[]>([])
const listings = ref<ListingVO[]>([])
const featuredLots = ref<MarketLot[]>([])

const homeMetrics = computed(() => [
  { label: '进行中拍场', value: String(auctions.value.length), note: '实时同步最新出价', icon: Gavel },
  { label: '在售拍品总数', value: String(listings.value.length), note: '全平台单库存单元', icon: ShieldCheck },
  { label: '24h 秒杀', value: String(listings.value.filter((i) => i.status === 'SECKILL').length), note: '流拍自动降级通道', icon: Zap },
  { label: '30d 一口价', value: String(listings.value.filter((i) => i.status === 'SHOP').length), note: '单件担保直购', icon: Store },
])

async function load(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const [auctionPage, listingPage] = await Promise.all([
      apiRequest<CursorPage<AuctionVO>>('/auctions?limit=12').catch(() => ({ items: [], nextCursor: null })),
      apiRequest<CursorPage<ListingVO>>('/listings?limit=30').catch(() => ({ items: [], nextCursor: null })),
    ])
    auctions.value = auctionPage.items
    listings.value = listingPage.items

    const listingById = new Map(listingPage.items.map((item) => [item.id, item]))
    const auctionLots = auctionPage.items.flatMap((auction, index) => {
      const listing = listingById.get(auction.listingId)
      return listing ? [listingToMarketLot(listing, auction, index, 'auction')] : []
    })
    const channelLots = listingPage.items
      .filter((item) => item.status === 'SECKILL' || item.status === 'SHOP')
      .map((item, index) => listingToMarketLot(item, null, auctionLots.length + index))
    featuredLots.value = [...auctionLots, ...channelLots].slice(0, 6)
  } catch (cause) {
    error.value = errorMessage(cause)
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="space-y-12">
    <!-- Hero -->
    <section class="grid items-center gap-8 rounded-2xl border border-slate-200/80 bg-white p-7 sm:p-10 lg:grid-cols-12">
      <div class="lg:col-span-6">
        <span class="inline-flex items-center gap-1.5 rounded-full bg-slate-100 px-3 py-1 font-mono text-[11px] font-semibold tracking-wider text-slate-700">
          <span class="h-1.5 w-1.5 rounded-full bg-red-600" />
          REAL-TIME AUCTION · FAIR TRADE
        </span>
        <h1 class="mt-4 text-3xl font-extrabold tracking-tight text-slate-900 sm:text-4xl lg:leading-[1.18]">
          让每件旧物在透明规则下<br class="hidden sm:inline" />找到下一位主人
        </h1>
        <p class="mt-4 max-w-xl text-sm leading-relaxed text-slate-500 sm:text-[15px]">
          LotFlow 围绕单库存流转构建公平拍场：防狙击延拍、流拍自动降级 24h 秒杀与 30d 商城，并配备可溯源规则的 AI 交易助手辅助查规、估值与确认操作。
        </p>
        <div class="mt-6 flex flex-wrap items-center gap-3">
          <RouterLink
            to="/auctions"
            class="inline-flex items-center gap-2 rounded-lg bg-slate-900 px-5 py-2.5 text-sm font-semibold text-white transition-colors hover:bg-slate-800"
          >
            <Gavel :size="15" /> 进入实时拍场
          </RouterLink>
          <RouterLink
            to="/assistant"
            class="inline-flex items-center gap-2 rounded-lg border border-slate-300 bg-white px-5 py-2.5 text-sm font-semibold text-slate-800 transition-colors hover:border-slate-900"
          >
            <Sparkles :size="15" class="text-red-600" /> 体验 AI 助手
          </RouterLink>
        </div>
      </div>

      <div class="lg:col-span-6">
        <div class="rounded-xl border border-slate-200/80 bg-slate-50/50 p-5">
          <div class="mb-4 flex items-center justify-between">
            <div>
              <p class="font-mono text-[11px] font-semibold tracking-wider text-slate-400 uppercase">THE LOTFLOW PATH</p>
              <h2 class="mt-0.5 text-sm font-bold text-slate-900">单一库存 · 三级有序流转</h2>
            </div>
            <span class="font-mono text-[11px] font-medium text-slate-500">商城价 ≤ 秒杀价 ≤ 起拍价</span>
          </div>
          <ChannelPath />
        </div>
      </div>
    </section>

    <!-- Metrics -->
    <section class="grid grid-cols-2 gap-4 lg:grid-cols-4">
      <div
        v-for="metric in homeMetrics"
        :key="metric.label"
        class="rounded-xl border border-slate-200/80 bg-white p-5"
      >
        <div class="flex items-center justify-between text-slate-400">
          <span class="text-xs font-medium text-slate-500">{{ metric.label }}</span>
          <component :is="metric.icon" :size="16" />
        </div>
        <div class="mt-2 font-mono text-2xl font-bold tracking-tight text-slate-900 tabular-nums">
          <span v-if="loading" class="inline-block h-7 w-12 animate-pulse rounded bg-slate-100" />
          <template v-else>{{ metric.value }}</template>
        </div>
        <p class="mt-1 text-xs text-slate-400">{{ metric.note }}</p>
      </div>
    </section>

    <!-- Featured Lots -->
    <section>
      <div class="mb-5 flex items-end justify-between gap-4">
        <div>
          <h2 class="text-xl font-bold tracking-tight text-slate-900">正在流转的拍品</h2>
          <p class="mt-1 text-xs text-slate-500">覆盖公开拍卖、24h 秒杀与 30d 一口价商城，所有价格与时间均来自服务端实时状态。</p>
        </div>
        <RouterLink
          to="/auctions"
          class="inline-flex items-center gap-1 text-xs font-semibold text-slate-700 transition-colors hover:text-red-600"
        >
          查看全部拍品 <ArrowRight :size="14" />
        </RouterLink>
      </div>

      <div v-if="loading" class="grid gap-5 sm:grid-cols-2 lg:grid-cols-3">
        <div v-for="n in 3" :key="n" class="h-80 animate-pulse rounded-xl border border-slate-200 bg-white p-4">
          <div class="h-44 rounded-lg bg-slate-100" />
          <div class="mt-4 h-4 w-2/3 rounded bg-slate-100" />
          <div class="mt-2 h-3 w-full rounded bg-slate-100" />
        </div>
      </div>

      <div v-else-if="featuredLots.length" class="grid gap-5 sm:grid-cols-2 lg:grid-cols-3">
        <LotCard v-for="lot in featuredLots" :key="lot.id" :lot="lot" />
      </div>

      <EmptyState
        v-else
        :title="error ? '暂时无法读取拍品列表' : '当前还没有公开展示的拍品'"
        :description="error || '使用顶部「演示角色」切换为卖家发起一场拍卖，或等审核通过后自动展示。'"
        :action-text="error ? '重试加载' : ''"
        @action="load"
      />
    </section>

    <!-- AI Boundary Callout -->
    <section class="flex flex-col items-start justify-between gap-4 rounded-2xl border border-slate-200/80 bg-slate-900 p-6 text-white sm:flex-row sm:items-center sm:p-8">
      <div class="flex items-start gap-4">
        <span class="flex h-11 w-11 shrink-0 items-center justify-center rounded-xl bg-white/10 text-white">
          <Bot :size="22" />
        </span>
        <div>
          <h3 class="text-base font-bold">AI 交易助手 · 规则有据可查，关键操作需你亲自确认</h3>
          <p class="mt-1 max-w-2xl text-xs leading-relaxed text-slate-300">
            所有规则解答均附带可点击溯源条款 [K1]，方便随时核对原文；涉及商品改价、下架等关键操作一律先展示确认卡片，由你亲自确认后才会生效。
          </p>
        </div>
      </div>
      <RouterLink
        to="/assistant"
        class="inline-flex shrink-0 items-center gap-1.5 rounded-lg bg-white px-4 py-2.5 text-xs font-semibold text-slate-900 transition-colors hover:bg-slate-100"
      >
        立即对话 <ArrowRight :size="14" />
      </RouterLink>
    </section>
  </div>
</template>
