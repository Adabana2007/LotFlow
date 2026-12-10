<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { RefreshCw, ShieldCheck, Store, Zap } from 'lucide-vue-next'
import LotCard from '@/components/LotCard.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type { CursorPage, ListingVO } from '@/types/api'
import type { MarketLot } from '@/types/catalog'
import { listingToMarketLot } from '@/utils/catalog'
import { CORE_CATEGORIES, calcSavedAmount } from '@/utils/format'

const props = defineProps<{ channel: 'seckill' | 'shop' }>()
const route = useRoute()
const router = useRouter()

const isSeckill = computed(() => props.channel === 'seckill')
const loading = ref(true)
const error = ref('')
const lots = ref<MarketLot[]>([])

const selectedCategory = ref(String(route.query.category || ''))
const selectedCondition = ref('')
const minPrice = ref('')
const maxPrice = ref('')
const sortKey = ref<'default' | 'discount' | 'priceAsc' | 'priceDesc'>('default')

const conditionOptions = [
  { code: '', label: '全部成色' },
  { code: 'NEW', label: '全新' },
  { code: 'LIKE_NEW', label: '几乎全新' },
  { code: 'GOOD', label: '成色良好' },
]

const visibleLots = computed(() => {
  const filtered = lots.value.filter((lot) => {
    if (selectedCategory.value && lot.categoryCode !== selectedCategory.value) return false
    if (!isSeckill.value && selectedCondition.value && lot.conditionCode !== selectedCondition.value) return false
    const p = Number(lot.price)
    if (!isSeckill.value && minPrice.value && p < Number(minPrice.value)) return false
    if (!isSeckill.value && maxPrice.value && p > Number(maxPrice.value)) return false
    return true
  })

  if (sortKey.value === 'discount') {
    return [...filtered].sort(
      (a, b) => calcSavedAmount(b.startPrice, b.price) - calcSavedAmount(a.startPrice, a.price),
    )
  }
  if (sortKey.value === 'priceAsc') {
    return [...filtered].sort((a, b) => Number(a.price) - Number(b.price))
  }
  if (sortKey.value === 'priceDesc') {
    return [...filtered].sort((a, b) => Number(b.price) - Number(a.price))
  }
  return filtered
})

function selectCategory(code: string): void {
  selectedCategory.value = code
  void router.replace({ query: code ? { category: code } : {} })
}

async function load(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const page = await apiRequest<CursorPage<ListingVO>>('/listings?limit=80')
    const targetStatus = props.channel === 'seckill' ? 'SECKILL' : 'SHOP'
    lots.value = page.items
      .filter((listing) => listing.status === targetStatus)
      .map((listing, index) => listingToMarketLot(listing, null, index, props.channel))
  } catch (cause) {
    error.value = errorMessage(cause)
  } finally {
    loading.value = false
  }
}

onMounted(load)
watch(
  () => props.channel,
  () => {
    selectedCondition.value = ''
    minPrice.value = ''
    maxPrice.value = ''
    sortKey.value = isSeckill.value ? 'discount' : 'default'
    void load()
  },
)
watch(
  () => route.query.category,
  (val) => {
    selectedCategory.value = String(val || '')
  },
)
</script>

<template>
  <div class="space-y-6">
    <!-- 差异化频道顶部头图 -->
    <section
      v-if="isSeckill"
      class="flex flex-col items-start justify-between gap-4 rounded-3xl bg-gradient-to-r from-amber-500 via-orange-500 to-red-600 p-6 text-white sm:flex-row sm:items-center sm:p-8"
    >
      <div>
        <span class="inline-flex items-center gap-1.5 rounded-full bg-white/20 px-3 py-1 text-xs font-bold backdrop-blur-xs">
          <Zap :size="13" /> 24 小时限时特惠
        </span>
        <h1 class="mt-3 text-2xl font-extrabold tracking-tight sm:text-3xl">24h 限时秒杀</h1>
        <p class="mt-1.5 max-w-xl text-xs text-white/90 sm:text-sm">
          直降特惠好物限时抢购，无需冻结保证金，下单即为你锁单 15 分钟，先到先得。
        </p>
      </div>
      <div class="flex items-center gap-2">
        <span class="rounded-full bg-black/20 px-4 py-2 font-mono text-xs font-bold backdrop-blur-xs tabular-nums">
          在抢 {{ visibleLots.length }} 件
        </span>
        <button
          type="button"
          class="inline-flex items-center gap-1 rounded-full bg-white px-4 py-2 text-xs font-bold text-slate-900 transition-colors hover:bg-slate-100"
          :disabled="loading"
          @click="load"
        >
          <RefreshCw :size="13" :class="{ 'animate-spin': loading }" /> 刷新
        </button>
      </div>
    </section>

    <section
      v-else
      class="flex flex-col items-start justify-between gap-4 rounded-3xl border border-slate-200/90 bg-white p-6 sm:flex-row sm:items-center sm:p-8"
    >
      <div>
        <span class="inline-flex items-center gap-1.5 rounded-full bg-slate-100 px-3 py-1 text-xs font-semibold text-slate-700">
          <Store :size="13" /> 明码标价 · 平台担保
        </span>
        <h1 class="mt-3 text-2xl font-extrabold tracking-tight text-slate-950 sm:text-3xl">精选一口价商城</h1>
        <p class="mt-1.5 max-w-xl text-xs text-slate-500 sm:text-sm">
          实拍核验，无需等待竞拍，看中即可直接下单，确认收货无误后平台再向卖家结算。
        </p>
      </div>
      <div class="flex items-center gap-3 text-xs text-slate-500">
        <span class="inline-flex items-center gap-1.5 rounded-full bg-emerald-50 px-3.5 py-1.5 font-semibold text-emerald-700">
          <ShieldCheck :size="14" /> 担保交易 · 共 {{ visibleLots.length }} 件
        </span>
      </div>
    </section>

    <!-- 8 大通用分类条 -->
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

    <!-- 频道专属筛选与排序栏 -->
    <div class="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-slate-200/80 bg-white px-4 py-3">
      <div class="flex flex-wrap items-center gap-1.5">
        <button
          v-if="isSeckill"
          type="button"
          class="rounded-lg px-3 py-1.5 text-xs font-semibold transition-colors"
          :class="sortKey === 'discount' || sortKey === 'default' ? 'bg-slate-900 text-white' : 'text-slate-600 hover:bg-slate-100'"
          @click="sortKey = 'discount'"
        >
          优惠力度优先
        </button>
        <button
          v-else
          type="button"
          class="rounded-lg px-3 py-1.5 text-xs font-semibold transition-colors"
          :class="sortKey === 'default' ? 'bg-slate-900 text-white' : 'text-slate-600 hover:bg-slate-100'"
          @click="sortKey = 'default'"
        >
          综合推荐
        </button>
        <button
          type="button"
          class="rounded-lg px-3 py-1.5 text-xs font-semibold transition-colors"
          :class="sortKey === 'priceAsc' ? 'bg-slate-900 text-white' : 'text-slate-600 hover:bg-slate-100'"
          @click="sortKey = 'priceAsc'"
        >
          价格从低到高
        </button>
        <button
          type="button"
          class="rounded-lg px-3 py-1.5 text-xs font-semibold transition-colors"
          :class="sortKey === 'priceDesc' ? 'bg-slate-900 text-white' : 'text-slate-600 hover:bg-slate-100'"
          @click="sortKey = 'priceDesc'"
        >
          价格从高到低
        </button>
      </div>

      <!-- 一口价商城额外提供成色与价格区间筛选 -->
      <div v-if="!isSeckill" class="flex flex-wrap items-center gap-2">
        <select
          v-model="selectedCondition"
          class="h-8 rounded-lg border border-slate-200 bg-slate-50 px-2.5 text-xs text-slate-700 outline-none focus:border-slate-900"
        >
          <option v-for="opt in conditionOptions" :key="opt.code" :value="opt.code">
            {{ opt.label }}
          </option>
        </select>
        <div class="flex items-center gap-1.5 text-xs text-slate-400">
          <input
            v-model="minPrice"
            inputmode="decimal"
            placeholder="¥ 最低"
            class="h-8 w-20 rounded-lg border border-slate-200 bg-slate-50 px-2.5 font-mono text-xs text-slate-800 outline-none focus:border-slate-900 focus:bg-white"
          />
          <span>-</span>
          <input
            v-model="maxPrice"
            inputmode="decimal"
            placeholder="¥ 最高"
            class="h-8 w-20 rounded-lg border border-slate-200 bg-slate-50 px-2.5 font-mono text-xs text-slate-800 outline-none focus:border-slate-900 focus:bg-white"
          />
        </div>
      </div>
    </div>

    <!-- 商品网格 -->
    <div v-if="loading" class="grid gap-5 sm:grid-cols-2 lg:grid-cols-4">
      <div v-for="n in 4" :key="n" class="h-80 animate-pulse rounded-2xl border border-slate-200 bg-white p-4" />
    </div>

    <div v-else-if="visibleLots.length" class="grid gap-5 sm:grid-cols-2 lg:grid-cols-4">
      <LotCard v-for="lot in visibleLots" :key="lot.id" :lot="lot" compact />
    </div>

    <EmptyState
      v-else
      :title="error ? '暂时无法加载商品' : `暂无符合条件的${isSeckill ? '秒杀' : '商城'}商品`"
      :description="error || '试试切换分类或放宽筛选条件，也可以去实时拍场逛逛。'"
      :action-text="selectedCategory ? '查看全部分类' : error ? '重新加载' : ''"
      @action="selectedCategory ? selectCategory('') : load()"
    />
  </div>
</template>
