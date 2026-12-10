<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Gavel, RefreshCw, Search } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import LotCard from '@/components/LotCard.vue'
import StatusPill from '@/components/StatusPill.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type { AuctionVO, CursorPage, ListingVO } from '@/types/api'
import type { MarketLot } from '@/types/catalog'
import { listingToMarketLot } from '@/utils/catalog'
import { CORE_CATEGORIES } from '@/utils/format'

const route = useRoute()
const router = useRouter()

const loading = ref(true)
const error = ref('')
const lots = ref<MarketLot[]>([])
const searchText = ref('')
const selectedCategory = ref(String(route.query.category || ''))
const activeSort = ref<'ending' | 'hot' | 'priceAsc' | 'priceDesc'>('ending')

const sortOptions = [
  { key: 'ending' as const, label: '即将截拍' },
  { key: 'hot' as const, label: '出价热门' },
  { key: 'priceAsc' as const, label: '价格从低到高' },
  { key: 'priceDesc' as const, label: '价格从高到低' },
]

const visibleLots = computed(() => {
  const term = searchText.value.trim().toLowerCase()
  const filtered = lots.value.filter((lot) => {
    if (selectedCategory.value && lot.categoryCode !== selectedCategory.value) return false
    if (term && !`${lot.title}${lot.category}${lot.sellerName || ''}`.toLowerCase().includes(term)) return false
    return true
  })

  if (activeSort.value === 'ending') {
    return [...filtered].sort((a, b) => {
      const tA = a.endsAt ? new Date(a.endsAt).getTime() : Number.MAX_SAFE_INTEGER
      const tB = b.endsAt ? new Date(b.endsAt).getTime() : Number.MAX_SAFE_INTEGER
      return tA - tB
    })
  }
  if (activeSort.value === 'hot') {
    return [...filtered].sort((a, b) => (b.bidCount ?? 0) - (a.bidCount ?? 0))
  }
  if (activeSort.value === 'priceAsc') {
    return [...filtered].sort((a, b) => Number(a.price) - Number(b.price))
  }
  return [...filtered].sort((a, b) => Number(b.price) - Number(a.price))
})

function selectCategory(code: string): void {
  selectedCategory.value = code
  const nextQuery = code ? { category: code } : {}
  void router.replace({ query: nextQuery })
}

async function loadAuctions(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const [auctionPage, listingPage] = await Promise.all([
      apiRequest<CursorPage<AuctionVO>>('/auctions?limit=40'),
      apiRequest<CursorPage<ListingVO>>('/listings?limit=80'),
    ])
    const listingMap = new Map(listingPage.items.map((item) => [item.id, item]))
    const hydrated: MarketLot[] = []
    const liveAuctions = auctionPage.items.filter((auction) => auction.status === 'LIVE')
    for (let i = 0; i < liveAuctions.length; i += 1) {
      const auction = liveAuctions[i]
      if (!auction) continue
      const listing = listingMap.get(auction.listingId)
      if (listing && listing.status === 'AUCTION_LIVE') {
        hydrated.push(listingToMarketLot(listing, auction, i, 'auction'))
      }
    }
    lots.value = hydrated
  } catch (cause) {
    error.value = errorMessage(cause)
  } finally {
    loading.value = false
  }
}

watch(
  () => route.query.category,
  (val) => {
    selectedCategory.value = String(val || '')
  },
)

onMounted(loadAuctions)
</script>

<template>
  <div class="space-y-6">
    <PageHeading
      title="实时拍场"
      description="公开透明竞价，结拍前 2 分钟出价自动顺延防抢拍，未拍中保证金即时退回。"
    >
      <template #actions>
        <StatusPill :text="`${visibleLots.length} 场正在热拍`" tone="auction" dot />
        <button
          type="button"
          class="inline-flex items-center gap-1.5 rounded-full border border-slate-200 bg-white px-3.5 py-1.5 text-xs font-medium text-slate-700 transition-colors hover:border-slate-400"
          :disabled="loading"
          @click="loadAuctions"
        >
          <RefreshCw :size="13" :class="{ 'animate-spin': loading }" /> 刷新
        </button>
      </template>
    </PageHeading>

    <!-- 分类筛选条 -->
    <div class="flex flex-wrap items-center gap-2">
      <button
        type="button"
        class="rounded-full px-3.5 py-1.5 text-xs font-semibold transition-colors"
        :class="!selectedCategory ? 'bg-slate-900 text-white' : 'border border-slate-200 bg-white text-slate-600 hover:border-slate-400'"
        @click="selectCategory('')"
      >
        全部分类
      </button>
      <button
        v-for="cat in CORE_CATEGORIES"
        :key="cat.code"
        type="button"
        class="rounded-full px-3.5 py-1.5 text-xs font-medium transition-colors"
        :class="
          selectedCategory === cat.code
            ? 'bg-slate-900 text-white'
            : 'border border-slate-200 bg-white text-slate-600 hover:border-slate-400 hover:text-slate-900'
        "
        @click="selectCategory(cat.code)"
      >
        {{ cat.label }}
      </button>
    </div>

    <!-- 排序与关键词过滤 -->
    <div class="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-slate-200/80 bg-white px-4 py-3">
      <div class="flex flex-wrap items-center gap-1.5">
        <span class="mr-1 inline-flex items-center gap-1 text-xs font-medium text-slate-400">
          <Gavel :size="13" /> 排序
        </span>
        <button
          v-for="opt in sortOptions"
          :key="opt.key"
          type="button"
          class="rounded-lg px-3 py-1.5 text-xs font-semibold transition-colors"
          :class="activeSort === opt.key ? 'bg-slate-900 text-white' : 'text-slate-600 hover:bg-slate-100 hover:text-slate-900'"
          @click="activeSort = opt.key"
        >
          {{ opt.label }}
        </button>
      </div>

      <label class="relative w-full sm:w-56">
        <Search :size="14" class="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-slate-400" />
        <input
          v-model="searchText"
          placeholder="在拍场中筛选物品名称"
          class="h-9 w-full rounded-full border border-slate-200 bg-slate-50 pr-3.5 pl-8 text-xs text-slate-800 outline-none focus:border-slate-900 focus:bg-white"
        />
      </label>
    </div>

    <!-- 拍品网格 -->
    <div v-if="loading" class="grid gap-5 sm:grid-cols-2 lg:grid-cols-4">
      <div v-for="n in 8" :key="n" class="h-80 animate-pulse rounded-2xl border border-slate-200 bg-white p-4" />
    </div>

    <div v-else-if="visibleLots.length" class="grid gap-5 sm:grid-cols-2 lg:grid-cols-4">
      <LotCard v-for="lot in visibleLots" :key="lot.id" :lot="lot" compact />
    </div>

    <EmptyState
      v-else
      :title="error ? '暂时无法加载拍场商品' : '该分类下暂无正在进行的拍卖'"
      :description="error || '可以切换其他分类看看，或前往 24h 秒杀与一口价商城逛逛。'"
      :action-text="selectedCategory ? '查看全部分类' : error ? '重新加载' : ''"
      @action="selectedCategory ? selectCategory('') : loadAuctions()"
    />
  </div>
</template>
