<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { ArrowRight, Gavel, RefreshCw } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import StatusPill from '@/components/StatusPill.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type { BidHistoryVO, CursorPage } from '@/types/api'
import { formatDateTime, formatMoney, statusText } from '@/utils/format'

const loading = ref(true)
const loadingMore = ref(false)
const error = ref('')
const rows = ref<BidHistoryVO[]>([])
const nextCursor = ref<string | null>(null)
const filter = ref<'ALL' | 'LEADING' | 'ENDED'>('ALL')

const visible = computed(() =>
  rows.value.filter((row) => {
    if (filter.value === 'ALL') return true
    if (filter.value === 'LEADING') return row.auctionStatus === 'LIVE'
    return row.auctionStatus !== 'LIVE'
  }),
)

async function load(reset = true): Promise<void> {
  if (reset) {
    loading.value = true
    rows.value = []
    nextCursor.value = null
  } else {
    loadingMore.value = true
  }
  error.value = ''
  try {
    const cursor = !reset && nextCursor.value ? `&cursor=${encodeURIComponent(nextCursor.value)}` : ''
    const page = await apiRequest<CursorPage<BidHistoryVO>>(`/auctions/mine/bids?limit=30${cursor}`)
    rows.value = reset ? page.items : [...rows.value, ...page.items]
    nextCursor.value = page.nextCursor
  } catch (cause) {
    error.value = errorMessage(cause)
  } finally {
    loading.value = false
    loadingMore.value = false
  }
}

onMounted(() => load(true))
</script>

<template>
  <div class="space-y-5">
    <PageHeading eyebrow="MY BIDS" title="我的出价" description="按时间倒序保留你的全部历史出价与对应冻结保证金。">
      <template #actions>
        <RouterLink to="/auctions" class="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 hover:border-slate-900">
          <Gavel :size="14" /> 去拍场
        </RouterLink>
      </template>
    </PageHeading>

    <div class="flex flex-wrap items-center justify-between gap-2">
      <div class="flex gap-1.5">
        <button
          v-for="item in [
            { value: 'ALL' as const, label: '全部记录' },
            { value: 'LEADING' as const, label: '进行中' },
            { value: 'ENDED' as const, label: '已结束' },
          ]"
          :key="item.value"
          type="button"
          class="rounded-full px-3 py-1 text-xs font-medium"
          :class="filter === item.value ? 'bg-slate-900 text-white' : 'border border-slate-200 bg-white text-slate-600'"
          @click="filter = item.value"
        >
          {{ item.label }}
        </button>
      </div>
      <button type="button" class="inline-flex items-center gap-1 rounded-lg border border-slate-200 bg-white px-3 py-1.5 text-xs text-slate-600 hover:border-slate-400" @click="load(true)">
        <RefreshCw :size="13" /> 刷新
      </button>
    </div>

    <div v-if="visible.length" class="space-y-3">
      <article
        v-for="row in visible"
        :key="row.id"
        class="flex flex-col justify-between gap-4 rounded-xl border border-slate-200/80 bg-white p-4 sm:flex-row sm:items-center"
      >
        <div class="min-w-0 space-y-1">
          <div class="flex items-center gap-1.5">
            <StatusPill :text="statusText(row.auctionStatus)" :tone="row.auctionStatus === 'LIVE' ? 'auction' : 'neutral'" />
            <StatusPill :text="row.bidStatus === 'VALID' ? '有效出价' : '已取消'" :tone="row.bidStatus === 'VALID' ? 'success' : 'danger'" />
          </div>
          <h3 class="truncate text-sm font-bold text-slate-900">{{ row.listingTitle }}</h3>
          <p class="font-mono text-[11px] text-slate-400">拍场 #{{ row.auctionId }} · {{ formatDateTime(row.createdAt) }}</p>
        </div>

        <div class="flex flex-wrap items-center gap-6">
          <div class="text-right">
            <span class="block text-[11px] text-slate-400">我的出价</span>
            <strong class="font-mono text-sm font-bold text-slate-900 tabular-nums">{{ formatMoney(row.amount) }}</strong>
          </div>
          <div class="text-right">
            <span class="block text-[11px] text-slate-400">当前价</span>
            <strong class="font-mono text-sm font-bold text-red-600 tabular-nums">{{ formatMoney(row.currentPrice) }}</strong>
          </div>
          <div class="text-right">
            <span class="block text-[11px] text-slate-400">保证金</span>
            <strong class="font-mono text-xs font-semibold text-slate-700 tabular-nums">{{ formatMoney(row.depositRequired) }}</strong>
          </div>
          <RouterLink
            :to="`/listings/${row.listingId}`"
            class="inline-flex items-center gap-1 rounded-lg border border-slate-200 px-3 py-1.5 text-xs font-medium text-slate-700 hover:border-slate-900"
          >
            详情 <ArrowRight :size="13" />
          </RouterLink>
        </div>
      </article>
    </div>

    <EmptyState
      v-else-if="!loading"
      :title="error ? '读取失败' : '暂无出价记录'"
      :description="error || '去拍场参与竞拍后，出价记录会显示在这里。'"
      :action-text="error ? '重试' : ''"
      @action="load(true)"
    />

    <div v-if="nextCursor" class="flex justify-center">
      <button type="button" :disabled="loadingMore" class="rounded-lg border border-slate-200 bg-white px-4 py-2 text-xs font-medium text-slate-700 hover:border-slate-900" @click="load(false)">
        {{ loadingMore ? '加载中…' : '加载更早记录' }}
      </button>
    </div>
  </div>
</template>
