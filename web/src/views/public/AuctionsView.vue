<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { Gavel, Radio, RefreshCw, Search, Store, Zap } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import LotCard from '@/components/LotCard.vue'
import StatusPill from '@/components/StatusPill.vue'
import CountdownText from '@/components/CountdownText.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type { AuctionVO, CursorPage, ListingVO } from '@/types/api'
import type { MarketLot } from '@/types/catalog'
import { listingToMarketLot } from '@/utils/catalog'
import { formatMoney, statusText } from '@/utils/format'

const loading = ref(true)
const error = ref('')
const lots = ref<MarketLot[]>([])
const searchText = ref('')
const activeFilter = ref('全部')
const filters = ['全部', '即将结束', '低起拍价', '出价热门']

const visibleLots = computed(() => {
  const term = searchText.value.trim().toLowerCase()
  const filtered = term
    ? lots.value.filter((lot) => `${lot.title}${lot.lotNo}${lot.category}`.toLowerCase().includes(term))
    : [...lots.value]
  if (activeFilter.value === '即将结束') {
    return filtered.sort((a, b) => new Date(a.endsAt || 0).getTime() - new Date(b.endsAt || 0).getTime())
  }
  if (activeFilter.value === '低起拍价') {
    return filtered.sort((a, b) => Number(a.startPrice) - Number(b.startPrice))
  }
  if (activeFilter.value === '出价热门') {
    return filtered.sort((a, b) => (b.bidCount || 0) - (a.bidCount || 0))
  }
  return filtered
})

const stats = computed(() => {
  const prices = lots.value.map((lot) => Number(lot.price)).filter(Number.isFinite)
  const endingSoon = lots.value.filter((lot) => {
    if (!lot.endsAt) return false
    const remaining = new Date(lot.endsAt).getTime() - Date.now()
    return remaining > 0 && remaining <= 60 * 60_000
  }).length
  return [
    { label: '进行中场次', value: String(lots.value.length) },
    { label: '1 小时内截拍', value: String(endingSoon) },
    { label: '最低当前价', value: prices.length ? formatMoney(String(Math.min(...prices))) : '—' },
    { label: '最高当前价', value: prices.length ? formatMoney(String(Math.max(...prices))) : '—' },
  ]
})

async function loadAuctions(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const page = await apiRequest<CursorPage<AuctionVO>>('/auctions?limit=20')
    const hydrated = await Promise.all(
      page.items.map(async (auction, index) => {
        try {
          const listing = await apiRequest<ListingVO>(`/listings/${auction.listingId}`)
          return listingToMarketLot(listing, auction, index, 'auction')
        } catch {
          return null
        }
      }),
    )
    lots.value = hydrated.filter((lot): lot is MarketLot => lot !== null)
  } catch (cause) {
    error.value = errorMessage(cause)
  } finally {
    loading.value = false
  }
}

onMounted(loadAuctions)
</script>

<template>
  <div class="space-y-6">
    <PageHeading
      eyebrow="AUCTION HALL"
      title="拍场大厅"
      description="所有拍品以平台统一时钟计时，支持结拍前防狙击顺延；点击任意拍品即可进入实时竞拍室。"
    >
      <template #actions>
        <StatusPill :text="`${lots.length} 场正在竞拍`" tone="auction" dot />
        <button
          type="button"
          class="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 transition-colors hover:border-slate-400"
          :disabled="loading"
          @click="loadAuctions"
        >
          <RefreshCw :size="13" :class="{ 'animate-spin': loading }" /> 刷新
        </button>
      </template>
    </PageHeading>

    <!-- 三渠道切换条 -->
    <div class="flex flex-wrap items-center justify-between gap-3">
      <div class="inline-flex rounded-xl border border-slate-200 bg-white p-1">
        <RouterLink
          to="/auctions"
          class="inline-flex items-center gap-1.5 rounded-lg bg-slate-900 px-3.5 py-1.5 text-xs font-semibold text-white"
        >
          <Gavel :size="13" /> 公开拍卖
        </RouterLink>
        <RouterLink
          to="/seckill"
          class="inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 text-xs font-medium text-slate-600 transition-colors hover:text-slate-900"
        >
          <Zap :size="13" /> 24h 秒杀
        </RouterLink>
        <RouterLink
          to="/shop"
          class="inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 text-xs font-medium text-slate-600 transition-colors hover:text-slate-900"
        >
          <Store :size="13" /> 一口价商城
        </RouterLink>
      </div>

      <div class="flex flex-wrap items-center gap-2">
        <div class="flex items-center gap-1">
          <button
            v-for="filter in filters"
            :key="filter"
            type="button"
            class="rounded-full px-3 py-1 text-xs font-medium transition-colors"
            :class="
              activeFilter === filter
                ? 'bg-slate-900 text-white'
                : 'border border-slate-200 bg-white text-slate-600 hover:border-slate-400'
            "
            @click="activeFilter = filter"
          >
            {{ filter }}
          </button>
        </div>

        <label class="relative">
          <Search :size="14" class="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-slate-400" />
          <input
            v-model="searchText"
            placeholder="筛选标题或编号"
            class="h-8 w-44 rounded-lg border border-slate-200 bg-white pr-3 pl-8 text-xs text-slate-800 outline-none focus:border-slate-900"
          />
        </label>
      </div>
    </div>

    <!-- 紧凑指标条 -->
    <div class="grid grid-cols-2 gap-3 sm:grid-cols-4">
      <div v-for="stat in stats" :key="stat.label" class="rounded-xl border border-slate-200/80 bg-white px-4 py-3.5">
        <span class="text-[11px] font-medium text-slate-500">{{ stat.label }}</span>
        <p class="mt-1 font-mono text-lg font-bold text-slate-900 tabular-nums">{{ stat.value }}</p>
      </div>
    </div>

    <!-- 拍品网格 -->
    <div v-if="loading" class="grid gap-5 sm:grid-cols-2 lg:grid-cols-4">
      <div v-for="n in 4" :key="n" class="h-72 animate-pulse rounded-xl border border-slate-200 bg-white p-4">
        <div class="h-36 rounded-lg bg-slate-100" />
        <div class="mt-4 h-4 w-3/4 rounded bg-slate-100" />
        <div class="mt-6 h-5 w-1/2 rounded bg-slate-100" />
      </div>
    </div>

    <div v-else-if="visibleLots.length" class="grid gap-5 sm:grid-cols-2 lg:grid-cols-4">
      <LotCard v-for="lot in visibleLots" :key="lot.id" :lot="lot" compact />
    </div>

    <EmptyState
      v-else
      :title="error ? '暂时无法读取拍卖列表' : '当前没有符合条件的拍卖'"
      :description="error || '你可以切换筛选条件，或使用演示卖家账号发起新拍品。'"
      :action-text="error ? '重新加载' : ''"
      @action="loadAuctions"
    />

    <!-- 实时场次速览表 -->
    <section v-if="visibleLots.length" class="overflow-hidden rounded-xl border border-slate-200/80 bg-white">
      <div class="flex items-center justify-between border-b border-slate-100 px-5 py-4">
        <div>
          <h2 class="text-sm font-bold text-slate-900">实时场次报价表</h2>
          <p class="text-xs text-slate-500">进入详情页自动实时同步最新出价与延拍动态</p>
        </div>
        <span class="inline-flex items-center gap-1.5 text-xs font-medium text-emerald-700">
          <Radio :size="13" /> 平台时间同步
        </span>
      </div>
      <div class="overflow-x-auto">
        <table class="w-full text-left text-xs">
          <thead class="border-b border-slate-100 bg-slate-50/70 text-slate-500">
            <tr>
              <th class="px-5 py-3 font-medium">拍品</th>
              <th class="px-4 py-3 font-medium">当前最高价</th>
              <th class="px-4 py-3 font-medium">出价次数</th>
              <th class="px-4 py-3 font-medium">剩余时间</th>
              <th class="px-4 py-3 font-medium">状态</th>
              <th class="px-5 py-3 text-right font-medium">操作</th>
            </tr>
          </thead>
          <tbody class="divide-y divide-slate-100">
            <tr v-for="lot in visibleLots.slice(0, 8)" :key="`row-${lot.id}`" class="hover:bg-slate-50/60">
              <td class="px-5 py-3.5">
                <p class="font-semibold text-slate-900">{{ lot.title }}</p>
                <span class="font-mono text-[11px] text-slate-400">LOT {{ lot.lotNo }} · {{ lot.category }}</span>
              </td>
              <td class="px-4 py-3.5 font-mono text-sm font-bold text-red-600 tabular-nums">
                {{ formatMoney(lot.price) }}
              </td>
              <td class="px-4 py-3.5 font-mono text-slate-700 tabular-nums">
                {{ lot.bidCount ?? 0 }} 次
              </td>
              <td class="px-4 py-3.5">
                <CountdownText v-if="lot.endsAt" :deadline="lot.endsAt" />
                <span v-else class="text-slate-400">—</span>
              </td>
              <td class="px-4 py-3.5">
                <StatusPill :text="statusText(lot.status)" tone="auction" />
              </td>
              <td class="px-5 py-3.5 text-right">
                <RouterLink
                  :to="`/listings/${lot.id}?channel=auction${lot.auctionId ? `&auctionId=${lot.auctionId}` : ''}`"
                  class="inline-flex items-center rounded-lg bg-slate-900 px-3 py-1.5 text-xs font-medium text-white transition-colors hover:bg-red-600"
                >
                  进入竞拍室
                </RouterLink>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>
  </div>
</template>
