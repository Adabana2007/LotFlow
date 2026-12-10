<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { Gavel, ShieldCheck, Store, TimerReset, Zap } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import LotCard from '@/components/LotCard.vue'
import StatusPill from '@/components/StatusPill.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type { CursorPage, ListingVO } from '@/types/api'
import type { MarketLot } from '@/types/catalog'
import { listingToMarketLot } from '@/utils/catalog'

const props = defineProps<{ channel: 'seckill' | 'shop' }>()
const isSeckill = computed(() => props.channel === 'seckill')
const loading = ref(true)
const error = ref('')
const lots = ref<MarketLot[]>([])

const title = computed(() => (isSeckill.value ? '24h 秒杀通道' : '30d 一口价商城'))
const eyebrow = computed(() => (isSeckill.value ? '24H FLASH CHANNEL' : '30D FIXED-PRICE SHOP'))
const description = computed(() =>
  isSeckill.value
    ? '流拍拍品的限期降级机会：单件库存、免买家保证金，下单后为你锁定库存 15 分钟。'
    : '单件一口价直购，无购物车与多件凑单，由平台虚拟钱包担保并在确认收货且争议期结束后结算。',
)

async function load(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const page = await apiRequest<CursorPage<ListingVO>>('/listings?limit=50')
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
watch(() => props.channel, load)
</script>

<template>
  <div class="space-y-6">
    <PageHeading :eyebrow="eyebrow" :title="title" :description="description">
      <template #actions>
        <StatusPill text="单库存单元" tone="success" />
        <StatusPill :text="isSeckill ? '15 分钟锁库存' : '30 天有效'" :tone="isSeckill ? 'seckill' : 'shop'" />
      </template>
    </PageHeading>

    <div class="flex flex-wrap items-center justify-between gap-3">
      <div class="inline-flex rounded-xl border border-slate-200 bg-white p-1">
        <RouterLink
          to="/auctions"
          class="inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 text-xs font-medium text-slate-600 transition-colors hover:text-slate-900"
        >
          <Gavel :size="13" /> 公开拍卖
        </RouterLink>
        <RouterLink
          to="/seckill"
          class="inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 text-xs font-semibold transition-colors"
          :class="isSeckill ? 'bg-slate-900 text-white' : 'text-slate-600 hover:text-slate-900'"
        >
          <Zap :size="13" /> 24h 秒杀
        </RouterLink>
        <RouterLink
          to="/shop"
          class="inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 text-xs font-semibold transition-colors"
          :class="!isSeckill ? 'bg-slate-900 text-white' : 'text-slate-600 hover:text-slate-900'"
        >
          <Store :size="13" /> 一口价商城
        </RouterLink>
      </div>
      <span class="font-mono text-xs text-slate-500 tabular-nums">
        {{ loading ? '加载中…' : `共 ${lots.length} 件在售` }}
      </span>
    </div>

    <div class="grid gap-3 rounded-xl border border-slate-200/80 bg-white p-5 sm:grid-cols-3">
      <div class="flex items-start gap-3">
        <TimerReset :size="17" class="mt-0.5 shrink-0 text-slate-700" />
        <div>
          <p class="text-xs font-semibold text-slate-900">单一有效渠道</p>
          <p class="mt-0.5 text-xs text-slate-500">同一商品任意时刻仅存在于拍卖、秒杀或商城之一。</p>
        </div>
      </div>
      <div class="flex items-start gap-3">
        <Zap :size="17" class="mt-0.5 shrink-0 text-amber-600" />
        <div>
          <p class="text-xs font-semibold text-slate-900">{{ isSeckill ? '单件锁单保护' : '价格链约束' }}</p>
          <p class="mt-0.5 text-xs text-slate-500">
            {{ isSeckill ? '先到先得防止超卖，15 分钟未付款自动释放库存。' : '商城一口价严格满足 商城价 ≤ 秒杀价 ≤ 起拍价。' }}
          </p>
        </div>
      </div>
      <div class="flex items-start gap-3">
        <ShieldCheck :size="17" class="mt-0.5 shrink-0 text-emerald-600" />
        <div>
          <p class="text-xs font-semibold text-slate-900">虚拟钱包担保</p>
          <p class="mt-0.5 text-xs text-slate-500">资金流水不可篡改，支持争议暂停结算与对账审计。</p>
        </div>
      </div>
    </div>

    <div v-if="loading" class="grid gap-5 sm:grid-cols-2 lg:grid-cols-4">
      <div v-for="n in 4" :key="n" class="h-72 animate-pulse rounded-xl border border-slate-200 bg-white p-4" />
    </div>

    <div v-else-if="lots.length" class="grid gap-5 sm:grid-cols-2 lg:grid-cols-4">
      <LotCard v-for="lot in lots" :key="lot.id" :lot="lot" />
    </div>

    <EmptyState
      v-else
      :title="error ? '暂时无法读取渠道商品' : `当前没有${isSeckill ? '秒杀' : '商城'}商品`"
      :description="error || '拍卖流拍并降级到该渠道的商品会实时出现在这里。'"
      :action-text="error ? '重新加载' : ''"
      @action="load"
    />
  </div>
</template>
