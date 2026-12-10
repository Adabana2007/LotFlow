<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { ArrowRight, Box, Clock3, ShoppingBag } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import StatusPill from '@/components/StatusPill.vue'
import CountdownText from '@/components/CountdownText.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type { CursorPage, OrderSummaryVO } from '@/types/api'
import { formatDateTime, formatMoney, sourceText, statusText } from '@/utils/format'

type RoleFilter = 'ALL' | 'BUYER' | 'SELLER'

const loading = ref(true)
const loadingMore = ref(false)
const error = ref('')
const rows = ref<OrderSummaryVO[]>([])
const nextCursor = ref<string | null>(null)
const role = ref<RoleFilter>('ALL')
const status = ref('')

const statusChoices = [
  { value: '', label: '全部状态' },
  { value: 'PENDING_PAYMENT', label: '待付款' },
  { value: 'SECOND_CHANCE', label: '顺延待付款' },
  { value: 'PAID', label: '待发货' },
  { value: 'SHIPPED', label: '待收货' },
  { value: 'DISPUTED', label: '争议中' },
  { value: 'COMPLETED', label: '已完成' },
]

const roleChoices: { value: RoleFilter; label: string }[] = [
  { value: 'ALL', label: '全部身份' },
  { value: 'BUYER', label: '我买到的' },
  { value: 'SELLER', label: '我卖出的' },
]

const pendingCount = computed(() =>
  rows.value.filter((r) => r.role === 'BUYER' && ['PENDING_PAYMENT', 'SECOND_CHANCE'].includes(r.status)).length,
)
const shipmentCount = computed(() => rows.value.filter((r) => r.role === 'SELLER' && r.status === 'PAID').length)
const disputeCount = computed(() => rows.value.filter((r) => r.status === 'DISPUTED').length)

function deadlineFor(order: OrderSummaryVO): string | null {
  if (['PENDING_PAYMENT', 'SECOND_CHANCE'].includes(order.status)) {
    return order.paymentDeadline || order.reservationExpiresAt
  }
  if (order.status === 'PAID' && order.role === 'SELLER') return order.shipDeadline
  return null
}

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
    const params = new URLSearchParams({ role: role.value, limit: '20' })
    if (status.value) params.set('status', status.value)
    if (!reset && nextCursor.value) params.set('cursor', nextCursor.value)
    const page = await apiRequest<CursorPage<OrderSummaryVO>>(`/orders?${params}`)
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
    <PageHeading eyebrow="ORDERS" title="我的订单" description="汇总买方与卖方履约订单，支持虚拟钱包支付、物流录入、确认收货与争议申请。">
      <template #actions>
        <RouterLink to="/workspace/listings" class="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 hover:border-slate-900">
          <ShoppingBag :size="14" /> 我的拍品
        </RouterLink>
      </template>
    </PageHeading>

    <div class="grid grid-cols-2 gap-3 sm:grid-cols-4">
      <div class="rounded-xl border border-slate-200/80 bg-white p-4"><span class="text-xs text-slate-500">当前列表</span><p class="mt-1 font-mono text-xl font-bold text-slate-900 tabular-nums">{{ rows.length }}</p></div>
      <div class="rounded-xl border border-slate-200/80 bg-white p-4"><span class="text-xs text-slate-500">待我付款</span><p class="mt-1 font-mono text-xl font-bold text-red-600 tabular-nums">{{ pendingCount }}</p></div>
      <div class="rounded-xl border border-slate-200/80 bg-white p-4"><span class="text-xs text-slate-500">待我发货</span><p class="mt-1 font-mono text-xl font-bold text-amber-700 tabular-nums">{{ shipmentCount }}</p></div>
      <div class="rounded-xl border border-slate-200/80 bg-white p-4"><span class="text-xs text-slate-500">争议中</span><p class="mt-1 font-mono text-xl font-bold text-slate-900 tabular-nums">{{ disputeCount }}</p></div>
    </div>

    <div class="flex flex-wrap items-center justify-between gap-3">
      <div class="flex gap-1.5">
        <button
          v-for="item in roleChoices"
          :key="item.value"
          type="button"
          class="rounded-full px-3 py-1 text-xs font-medium"
          :class="role === item.value ? 'bg-slate-900 text-white' : 'border border-slate-200 bg-white text-slate-600'"
          @click="role = item.value; load(true)"
        >
          {{ item.label }}
        </button>
      </div>
      <select
        v-model="status"
        class="h-8 rounded-lg border border-slate-200 bg-white px-3 text-xs text-slate-700 outline-none focus:border-slate-900"
        @change="load(true)"
      >
        <option v-for="item in statusChoices" :key="item.value" :value="item.value">{{ item.label }}</option>
      </select>
    </div>

    <div v-if="rows.length" class="space-y-3">
      <article v-for="order in rows" :key="order.id" class="rounded-xl border border-slate-200/80 bg-white p-4">
        <div class="flex flex-col justify-between gap-3 sm:flex-row sm:items-center">
          <div class="flex min-w-0 items-start gap-3">
            <span class="flex h-10 w-10 shrink-0 items-center justify-center rounded-lg bg-slate-100 text-slate-600">
              <Box :size="18" />
            </span>
            <div class="min-w-0">
              <div class="flex flex-wrap items-center gap-1.5">
                <StatusPill :text="order.role === 'BUYER' ? '买方' : '卖方'" tone="neutral" />
                <StatusPill :text="sourceText(order.sourceType)" :tone="order.sourceType === 'SECKILL' ? 'seckill' : order.sourceType === 'SHOP' ? 'shop' : 'auction'" />
                <StatusPill :text="statusText(order.status)" :tone="order.status === 'DISPUTED' ? 'danger' : ['PENDING_PAYMENT', 'SECOND_CHANCE', 'PAID'].includes(order.status) ? 'warning' : 'success'" />
              </div>
              <h3 class="mt-1 truncate text-sm font-bold text-slate-900">{{ order.listingTitle }}</h3>
              <p class="font-mono text-[11px] text-slate-400">{{ order.orderNo }} · 对方 {{ order.counterpartyName }}</p>
            </div>
          </div>

          <div class="text-left sm:text-right">
            <strong class="block font-mono text-base font-bold text-slate-900 tabular-nums">{{ formatMoney(order.amount) }}</strong>
            <span class="font-mono text-[11px] text-slate-400">{{ formatDateTime(order.createdAt) }}</span>
          </div>
        </div>

        <div class="mt-3 flex flex-wrap items-center justify-between gap-2 border-t border-slate-100 pt-3 text-xs">
          <div class="inline-flex items-center gap-1.5 text-slate-500">
            <Clock3 :size="13" />
            <template v-if="deadlineFor(order)">
              <span>{{ ['PENDING_PAYMENT', 'SECOND_CHANCE'].includes(order.status) ? '付款剩余' : '发货剩余' }}</span>
              <CountdownText :deadline="deadlineFor(order)" />
            </template>
            <span v-else>无待执行倒计时</span>
          </div>
          <RouterLink
            :to="`/orders/${order.id}`"
            class="inline-flex items-center gap-1 rounded-lg border border-slate-200 px-3 py-1 text-xs font-medium text-slate-700 hover:border-slate-900"
          >
            查看订单 <ArrowRight :size="13" />
          </RouterLink>
        </div>
      </article>
    </div>

    <EmptyState
      v-else-if="!loading"
      :title="error ? '订单读取失败' : '暂无订单'"
      :description="error || '完成拍卖成交、秒杀或商城购买后，订单会显示在这里。'"
      :action-text="error ? '重试' : ''"
      @action="load(true)"
    />

    <div v-if="nextCursor" class="flex justify-center">
      <button type="button" :disabled="loadingMore" class="rounded-lg border border-slate-200 bg-white px-4 py-2 text-xs font-medium text-slate-700" @click="load(false)">
        {{ loadingMore ? '加载中…' : '加载更多订单' }}
      </button>
    </div>
  </div>
</template>
