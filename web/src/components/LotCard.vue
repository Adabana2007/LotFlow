<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { Clock, Gavel, ShieldCheck, Zap } from 'lucide-vue-next'
import ProductArtwork from '@/components/ProductArtwork.vue'
import CountdownText from '@/components/CountdownText.vue'
import type { MarketLot } from '@/types/catalog'
import { calcSavedAmount, creditLevelText, formatMoneyShort } from '@/utils/format'

const props = withDefaults(
  defineProps<{
    lot: MarketLot
    compact?: boolean
  }>(),
  { compact: false },
)

const imageFailed = ref(false)
watch(
  () => props.lot.coverImageUrl,
  () => {
    imageFailed.value = false
  },
)
const hasPhoto = computed(() => Boolean(props.lot.coverImageUrl) && !imageFailed.value)

const savedAmount = computed(() => {
  if (props.lot.channel === 'auction') return 0
  return calcSavedAmount(props.lot.startPrice, props.lot.price)
})

const sellerName = computed(() => props.lot.sellerName || '实名卖家')
const creditLabel = computed(() => creditLevelText(props.lot.sellerCreditScore))

const targetLink = computed(() => {
  const auctionPart = props.lot.auctionId ? `&auctionId=${props.lot.auctionId}` : ''
  return `/listings/${props.lot.id}?channel=${props.lot.channel}${auctionPart}`
})
</script>

<template>
  <RouterLink
    :to="targetLink"
    class="group flex flex-col overflow-hidden rounded-2xl border border-slate-200/80 bg-white transition-all duration-200 hover:-translate-y-0.5 hover:border-slate-300 hover:shadow-md"
  >
    <!-- 商品主图 -->
    <div class="relative aspect-[4/3] w-full overflow-hidden bg-slate-100">
      <img
        v-if="hasPhoto"
        :src="lot.coverImageUrl!"
        :alt="lot.title"
        loading="lazy"
        class="h-full w-full object-cover transition-transform duration-500 group-hover:scale-105"
        @error="imageFailed = true"
      />
      <ProductArtwork v-else :kind="lot.artwork" :tone="lot.tone" :lot-no="lot.lotNo" />

      <!-- 左上角轻量频道徽标 -->
      <span
        v-if="lot.channel === 'auction'"
        class="absolute top-3 left-3 inline-flex items-center gap-1.5 rounded-full bg-red-600/95 px-2.5 py-1 text-[11px] font-semibold text-white shadow-xs backdrop-blur-xs"
      >
        <span class="h-1.5 w-1.5 animate-pulse rounded-full bg-white" />
        热拍中
      </span>
      <span
        v-else-if="lot.channel === 'seckill'"
        class="absolute top-3 left-3 inline-flex items-center gap-1 rounded-full bg-amber-500/95 px-2.5 py-1 text-[11px] font-bold text-white shadow-xs backdrop-blur-xs"
      >
        <Zap :size="11" />
        {{ savedAmount > 0 ? `立省 ¥${Math.round(savedAmount)}` : '24h 秒杀' }}
      </span>
      <span
        v-else
        class="absolute top-3 left-3 inline-flex items-center rounded-full bg-slate-900/75 px-2.5 py-1 text-[11px] font-medium text-white backdrop-blur-xs"
      >
        {{ lot.condition }}
      </span>

      <!-- 右上角成色或类目小标签（仅拍卖和秒杀显示成色，保持图片通透） -->
      <span
        v-if="lot.channel !== 'shop'"
        class="absolute top-3 right-3 rounded-full bg-white/90 px-2 py-0.5 text-[10px] font-medium text-slate-700 backdrop-blur-xs"
      >
        {{ lot.condition }}
      </span>
    </div>

    <!-- 信息区 -->
    <div class="flex flex-1 flex-col p-4">
      <h3
        class="line-clamp-2 min-h-[40px] text-[14px] leading-snug font-semibold text-slate-900 transition-colors group-hover:text-red-600"
      >
        {{ lot.title }}
      </h3>

      <p v-if="!compact && lot.subtitle" class="mt-1 line-clamp-1 text-xs text-slate-500">
        {{ lot.subtitle }}
      </p>

      <!-- 价格与状态行 -->
      <div class="mt-3 flex items-end justify-between gap-2">
        <div class="min-w-0">
          <div class="flex items-baseline gap-1.5">
            <strong
              class="font-mono text-lg font-extrabold tracking-tight tabular-nums"
              :class="lot.channel === 'shop' ? 'text-slate-950' : 'text-red-600'"
            >
              {{ formatMoneyShort(lot.price) }}
            </strong>
            <span
              v-if="savedAmount > 0"
              class="font-mono text-xs text-slate-400 line-through tabular-nums"
            >
              {{ formatMoneyShort(lot.startPrice) }}
            </span>
          </div>
          <span class="mt-0.5 block text-[11px] text-slate-400">
            <template v-if="lot.channel === 'auction'">
              当前最高价 · {{ lot.bidCount ?? 0 }} 次出价
            </template>
            <template v-else-if="lot.channel === 'seckill'">
              限时特惠 · 免保证金
            </template>
            <template v-else>
              一口价直购 · 担保交易
            </template>
          </span>
        </div>

        <div class="shrink-0 text-right">
          <template v-if="lot.endsAt">
            <span class="inline-flex items-center gap-0.5 text-[10px] text-slate-400">
              <Clock :size="10" /> 距截拍
            </span>
            <div class="mt-0.5">
              <CountdownText :deadline="lot.endsAt" />
            </div>
          </template>
          <span
            v-else-if="lot.channel === 'auction' && lot.bidCount !== null"
            class="inline-flex items-center gap-1 rounded-md bg-slate-100 px-2 py-0.5 font-mono text-[11px] font-medium text-slate-600 tabular-nums"
          >
            <Gavel :size="11" /> {{ lot.bidCount }} 次
          </span>
          <span
            v-else-if="lot.channel === 'seckill'"
            class="inline-flex items-center rounded-md bg-amber-50 px-2 py-0.5 text-[11px] font-semibold text-amber-700"
          >
            抢购中
          </span>
          <span
            v-else
            class="inline-flex items-center rounded-md bg-slate-100 px-2 py-0.5 text-[11px] font-medium text-slate-600"
          >
            现货
          </span>
        </div>
      </div>

      <!-- 底部卖家信任行 -->
      <div class="mt-auto pt-3">
        <div class="flex items-center justify-between border-t border-slate-100 pt-2.5 text-[11px] text-slate-500">
          <div class="flex min-w-0 items-center gap-1.5">
            <span class="flex h-5 w-5 shrink-0 items-center justify-center rounded-full bg-slate-100 text-[10px] font-bold text-slate-700">
              {{ sellerName.slice(0, 1) }}
            </span>
            <span class="truncate font-medium text-slate-700">{{ sellerName }}</span>
            <span class="inline-flex shrink-0 items-center gap-0.5 text-emerald-700">
              <ShieldCheck :size="11" /> {{ creditLabel }}
            </span>
          </div>
          <span class="shrink-0 text-slate-400">{{ lot.category }}</span>
        </div>
      </div>
    </div>
  </RouterLink>
</template>
