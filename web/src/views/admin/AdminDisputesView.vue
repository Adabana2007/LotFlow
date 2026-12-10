<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { ChevronRight, Search } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import StatusPill from '@/components/StatusPill.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type { CursorPage, DisputeVO } from '@/types/api'
import { formatFullDate, formatMoney } from '@/utils/format'

const loading = ref(true)
const loadingMore = ref(false)
const loadError = ref('')
const rows = ref<DisputeVO[]>([])
const nextCursor = ref<string | null>(null)
const search = ref('')
const stateFilter = ref('全部')

const visible = computed(() =>
  rows.value.filter((row) => {
    const kw = search.value.trim().toLowerCase()
    const matchText = !kw || `${row.orderNo}${row.listingTitle}${row.buyerName}${row.sellerName}${row.reason}`.toLowerCase().includes(kw)
    const matchState =
      stateFilter.value === '全部' ||
      (stateFilter.value === '待裁决' && row.disputeStatus === 'OPEN') ||
      (stateFilter.value === '已裁决' && row.disputeStatus === 'RESOLVED')
    return matchText && matchState
  }),
)

async function load(reset = true): Promise<void> {
  if (reset) {
    loading.value = true
    nextCursor.value = null
    loadError.value = ''
  } else {
    if (!nextCursor.value || loadingMore.value) return
    loadingMore.value = true
  }
  try {
    const cursor = reset ? '' : `&cursor=${encodeURIComponent(nextCursor.value || '')}`
    const page = await apiRequest<CursorPage<DisputeVO>>(`/admin/disputes?limit=50${cursor}`)
    rows.value = reset ? page.items : [...rows.value, ...page.items]
    nextCursor.value = page.nextCursor
  } catch (error) {
    loadError.value = errorMessage(error)
  } finally {
    loading.value = false
    loadingMore.value = false
  }
}

onMounted(() => load(true))
</script>

<template>
  <div class="space-y-5">
    <PageHeading eyebrow="DISPUTE OPERATIONS" title="交易争议裁决" description="核对买卖双方证据与平台担保货款；所有退款与结算由人工提交触发。">
      <template #actions><StatusPill text="人工裁决" tone="warning" /></template>
    </PageHeading>

    <div class="flex flex-wrap items-center justify-between gap-3">
      <div class="flex gap-1.5">
        <button
          v-for="s in ['全部', '待裁决', '已裁决']"
          :key="s"
          type="button"
          class="rounded-full px-3 py-1 text-xs font-medium"
          :class="stateFilter === s ? 'bg-slate-900 text-white' : 'border border-slate-200 bg-white text-slate-600'"
          @click="stateFilter = s"
        >
          {{ s }}
        </button>
      </div>
      <label class="relative">
        <Search :size="14" class="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-slate-400" />
        <input v-model="search" placeholder="搜索订单号、商品或当事人" class="h-8 w-56 rounded-lg border border-slate-200 bg-white pr-3 pl-8 text-xs outline-none focus:border-slate-900" />
      </label>
    </div>

    <div v-if="visible.length" class="space-y-3">
      <article v-for="row in visible" :key="row.id" class="flex flex-col justify-between gap-4 rounded-xl border border-slate-200/80 bg-white p-5 sm:flex-row sm:items-center">
        <div class="min-w-0 space-y-1">
          <StatusPill :text="row.disputeStatus === 'OPEN' ? '待人工裁决' : '已完成裁决'" :tone="row.disputeStatus === 'OPEN' ? 'warning' : 'success'" />
          <h3 class="truncate text-sm font-bold text-slate-900">{{ row.listingTitle }}</h3>
          <p class="line-clamp-1 text-xs text-slate-600">{{ row.reason }}</p>
          <span class="block font-mono text-[11px] text-slate-400">订单 {{ row.orderNo }} · 买家 {{ row.buyerName }} · 卖家 {{ row.sellerName }}</span>
        </div>
        <div class="flex shrink-0 items-center gap-5">
          <div class="text-right">
            <strong class="block font-mono text-base font-bold text-slate-900 tabular-nums">{{ formatMoney(row.escrowAmount || row.amount) }}</strong>
            <span class="font-mono text-[11px] text-slate-400">{{ formatFullDate(row.disputeOpenedAt) }}</span>
          </div>
          <RouterLink :to="`/admin/disputes/${row.id}`" class="inline-flex items-center gap-1 rounded-lg bg-slate-900 px-3 py-1.5 text-xs font-semibold text-white hover:bg-slate-800">
            核查裁决 <ChevronRight :size="13" />
          </RouterLink>
        </div>
      </article>
    </div>
    <EmptyState v-else-if="!loading" title="暂无匹配争议" :description="loadError || '当前筛选下没有交易争议。'" />

    <div v-if="nextCursor" class="flex justify-center">
      <button type="button" :disabled="loadingMore" class="rounded-lg border border-slate-200 bg-white px-4 py-2 text-xs" @click="load(false)">加载更多</button>
    </div>
  </div>
</template>
