<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { AlertTriangle, Search } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import StatusPill from '@/components/StatusPill.vue'
import CountdownText from '@/components/CountdownText.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type { CursorPage, OrderVO } from '@/types/api'
import { formatMoney, sourceText, statusText } from '@/utils/format'

const loading = ref(true)
const loadError = ref('')
const rows = ref<OrderVO[]>([])
const search = ref('')
const stateFilter = ref('全部')
const states = ['全部', '待付款', '已付款', '已发货', '争议中', '已完成']

const visible = computed(() =>
  rows.value.filter(
    (row) =>
      `${row.orderNo}${row.listingId}${row.id}`.toLowerCase().includes(search.value.trim().toLowerCase()) &&
      (stateFilter.value === '全部' || statusText(row.status) === stateFilter.value),
  ),
)

async function load(): Promise<void> {
  loading.value = true
  loadError.value = ''
  try {
    const page = await apiRequest<CursorPage<OrderVO>>('/admin/orders?limit=50')
    rows.value = page.items
  } catch (error) {
    loadError.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="space-y-5">
    <PageHeading eyebrow="ORDER OPERATIONS" title="订单运营" description="全平台支付、履约与争议状态总览。">
      <template #actions>
        <RouterLink to="/admin/inventory" class="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 hover:border-slate-900">
          <AlertTriangle :size="13" /> 库存释放诊断
        </RouterLink>
      </template>
    </PageHeading>

    <div class="flex flex-wrap items-center justify-between gap-3">
      <div class="flex flex-wrap gap-1.5">
        <button
          v-for="s in states"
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
        <input v-model="search" placeholder="搜索订单号或商品 ID" class="h-8 w-52 rounded-lg border border-slate-200 bg-white pr-3 pl-8 text-xs outline-none focus:border-slate-900" />
      </label>
    </div>

    <div class="overflow-hidden rounded-xl border border-slate-200/80 bg-white">
      <div class="overflow-x-auto">
        <table class="w-full text-left text-xs">
          <thead class="border-b border-slate-100 bg-slate-50 text-slate-500">
            <tr>
              <th class="px-4 py-3 font-medium">订单号</th>
              <th class="px-4 py-3 font-medium">商品</th>
              <th class="px-4 py-3 font-medium">渠道</th>
              <th class="px-4 py-3 font-medium">金额</th>
              <th class="px-4 py-3 font-medium">状态</th>
              <th class="px-4 py-3 font-medium">付款截止</th>
            </tr>
          </thead>
          <tbody class="divide-y divide-slate-100">
            <tr v-for="row in visible" :key="row.id" :class="row.status === 'DISPUTED' ? 'bg-red-50/40' : 'hover:bg-slate-50'">
              <td class="px-4 py-3 font-mono font-semibold text-slate-800">{{ row.orderNo }}</td>
              <td class="px-4 py-3 font-mono text-slate-600">#{{ row.listingId }}</td>
              <td class="px-4 py-3"><StatusPill :text="sourceText(row.sourceType)" :tone="row.sourceType === 'SECKILL' ? 'seckill' : row.sourceType === 'SHOP' ? 'shop' : 'auction'" /></td>
              <td class="px-4 py-3 font-mono font-bold tabular-nums text-slate-900">{{ formatMoney(row.amount) }}</td>
              <td class="px-4 py-3"><StatusPill :text="statusText(row.status)" :tone="row.status === 'DISPUTED' ? 'danger' : ['PENDING_PAYMENT', 'SECOND_CHANCE'].includes(row.status) ? 'warning' : 'success'" /></td>
              <td class="px-4 py-3"><CountdownText v-if="row.paymentDeadline" :deadline="row.paymentDeadline" /><span v-else class="text-slate-400">—</span></td>
            </tr>
          </tbody>
        </table>
      </div>
      <EmptyState v-if="!visible.length && !loading" title="暂无匹配订单" :description="loadError || '调整筛选条件后再试。'" />
    </div>
  </div>
</template>
