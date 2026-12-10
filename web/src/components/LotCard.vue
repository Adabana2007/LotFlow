<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { Clock, Gavel } from 'lucide-vue-next'
import ProductArtwork from '@/components/ProductArtwork.vue'
import StatusPill from '@/components/StatusPill.vue'
import CountdownText from '@/components/CountdownText.vue'
import type { MarketLot } from '@/types/catalog'
import { formatMoney } from '@/utils/format'

const props = withDefaults(
  defineProps<{
    lot: MarketLot
    compact?: boolean
  }>(),
  { compact: false },
)

const imageFailed = ref(false)
watch(() => props.lot.coverImageUrl, () => {
  imageFailed.value = false
})
const hasPhoto = computed(() => Boolean(props.lot.coverImageUrl) && !imageFailed.value)

const channelMeta = computed(() => {
  if (props.lot.channel === 'seckill') return { label: '24h 秒杀', tone: 'seckill' as const, priceLabel: '秒杀价' }
  if (props.lot.channel === 'shop') return { label: '一口价', tone: 'shop' as const, priceLabel: '商城价' }
  return { label: '拍卖中', tone: 'auction' as const, priceLabel: '当前价' }
})

const targetLink = computed(() => {
  const auctionPart = props.lot.auctionId ? `&auctionId=${props.lot.auctionId}` : ''
  return `/listings/${props.lot.id}?channel=${props.lot.channel}${auctionPart}`
})
</script>

<template>
  <RouterLink
    :to="targetLink"
    class="group flex flex-col overflow-hidden rounded-xl border border-slate-200/90 bg-white transition-colors duration-200 hover:border-slate-400"
  >
    <div class="p-3 pb-0">
      <div
        v-if="hasPhoto"
        class="relative aspect-[4/3] w-full overflow-hidden rounded-xl border border-slate-200/70 bg-slate-100"
      >
        <img
          :src="lot.coverImageUrl!"
          :alt="lot.title"
          loading="lazy"
          class="h-full w-full object-cover transition-transform duration-500 group-hover:scale-105"
          @error="imageFailed = true"
        />
        <span
          class="absolute top-2.5 left-2.5 rounded-md bg-slate-950/70 px-2 py-0.5 font-mono text-[10px] font-semibold text-white backdrop-blur-sm"
        >
          {{ lot.lotNo }}
        </span>
      </div>
      <ProductArtwork v-else :kind="lot.artwork" :tone="lot.tone" :lot-no="lot.lotNo" />
    </div>

    <div class="flex flex-1 flex-col p-4">
      <div class="flex items-center justify-between gap-2">
        <StatusPill :text="channelMeta.label" :tone="channelMeta.tone" :dot="lot.channel === 'auction'" />
        <span class="truncate text-[11px] text-slate-400">{{ lot.category }} · {{ lot.condition }}</span>
      </div>

      <h3 class="mt-2.5 line-clamp-1 text-[15px] font-semibold text-slate-900 transition-colors group-hover:text-red-600">
        {{ lot.title }}
      </h3>
      <p v-if="!compact" class="mt-1 line-clamp-2 text-xs leading-relaxed text-slate-500">
        {{ lot.subtitle }}
      </p>

      <div class="mt-auto pt-4">
        <div class="flex items-end justify-between border-t border-slate-100 pt-3">
          <div>
            <span class="block text-[11px] text-slate-400">{{ channelMeta.priceLabel }}</span>
            <strong
              class="font-mono text-lg font-bold tabular-nums"
              :class="lot.channel === 'auction' ? 'text-red-600' : 'text-slate-900'"
            >
              {{ formatMoney(lot.price) }}
            </strong>
          </div>

          <div class="text-right">
            <template v-if="lot.endsAt">
              <span class="inline-flex items-center gap-1 text-[11px] text-slate-400">
                <Clock :size="11" /> 剩余
              </span>
              <div class="mt-0.5">
                <CountdownText :deadline="lot.endsAt" />
              </div>
            </template>
            <span
              v-else-if="lot.bidCount !== null"
              class="inline-flex items-center gap-1 font-mono text-xs text-slate-500 tabular-nums"
            >
              <Gavel :size="12" /> {{ lot.bidCount }} 次出价
            </span>
            <span v-else class="text-xs text-slate-400">单件库存</span>
          </div>
        </div>
      </div>
    </div>
  </RouterLink>
</template>
