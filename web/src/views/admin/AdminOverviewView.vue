<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { use } from 'echarts/core'
import { CanvasRenderer } from 'echarts/renderers'
import { LineChart } from 'echarts/charts'
import { GridComponent, TooltipComponent } from 'echarts/components'
import VChart from 'vue-echarts'
import {
  Activity,
  ArrowRight,
  ClipboardCheck,
  MessageSquareWarning,
  ShieldAlert,
  TrendingUp,
  WalletCards,
} from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import StatusPill from '@/components/StatusPill.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type {
  AdminReportsVO,
  AdminUserVO,
  CursorPage,
  OrderVO,
  ReviewTaskVO,
  RiskEventVO,
} from '@/types/api'
import { formatMoney } from '@/utils/format'

use([CanvasRenderer, LineChart, GridComponent, TooltipComponent])

const loading = ref(true)
const loadError = ref('')
const reports = ref<AdminReportsVO | null>(null)
const reviews = ref<ReviewTaskVO[]>([])
const orders = ref<OrderVO[]>([])
const risks = ref<RiskEventVO[]>([])
const users = ref<AdminUserVO[]>([])

const pendingReviews = computed(() => reviews.value.filter((task) => task.status !== 'COMPLETED').length)
const riskReviews = computed(() => risks.value.filter((event) => event.requiresHumanReview).length)

const metrics = computed(() => {
  const s = reports.value?.summary
  return [
    { label: '已完成成交额 (GMV)', value: formatMoney(s?.completedGmv || '0.00'), note: '已结算订单真实汇总', tone: 'text-emerald-700' },
    { label: '平台担保余额', value: formatMoney(s?.escrowBalance || '0.00'), note: '待履约与争议冻结货款', tone: 'text-slate-900' },
    { label: '待付款订单', value: String(s?.pendingPaymentOrders ?? 0), note: '含顺延付款窗口', tone: 'text-amber-700' },
    { label: '争议中订单', value: String(s?.disputedOrders ?? 0), note: '暂停结算等待人工裁决', tone: 'text-red-600' },
  ]
})

const trendOption = computed(() => {
  const rows = (reports.value?.trend || []).slice(-14)
  return {
    tooltip: { trigger: 'axis' },
    grid: { top: 20, right: 16, bottom: 26, left: 52 },
    xAxis: {
      type: 'category',
      data: rows.map((r) => r.day.slice(5)),
      axisLine: { lineStyle: { color: '#e2e8f0' } },
      axisLabel: { color: '#64748b', fontSize: 11 },
    },
    yAxis: {
      type: 'value',
      splitLine: { lineStyle: { color: '#f1f5f9' } },
      axisLabel: { color: '#64748b', fontSize: 11 },
    },
    series: [
      {
        name: '成交额 (¥)',
        type: 'line',
        smooth: true,
        symbolSize: 6,
        itemStyle: { color: '#0f172a' },
        lineStyle: { width: 2.5, color: '#0f172a' },
        areaStyle: { color: 'rgba(15, 23, 42, 0.08)' },
        data: rows.map((r) => Number(r.completedAmount) || 0),
      },
    ],
  }
})

function channelLabel(ch: string): string {
  return ({ AUCTION: '公开拍卖', SECKILL: '24h 秒杀', SHOP: '30d 商城' } as Record<string, string>)[ch] || ch
}

async function load(): Promise<void> {
  loading.value = true
  loadError.value = ''
  const results = await Promise.allSettled([
    apiRequest<AdminReportsVO>('/admin/reports?days=30'),
    apiRequest<CursorPage<ReviewTaskVO>>('/admin/review-tasks?limit=100'),
    apiRequest<CursorPage<OrderVO>>('/admin/orders?limit=100'),
    apiRequest<CursorPage<RiskEventVO>>('/admin/risk-events?limit=100'),
    apiRequest<CursorPage<AdminUserVO>>('/admin/users?limit=100'),
  ])
  reports.value = results[0].status === 'fulfilled' ? results[0].value : null
  reviews.value = results[1].status === 'fulfilled' ? results[1].value.items : []
  orders.value = results[2].status === 'fulfilled' ? results[2].value.items : []
  risks.value = results[3].status === 'fulfilled' ? results[3].value.items : []
  users.value = results[4].status === 'fulfilled' ? results[4].value.items : []
  const failure = results.find((r) => r.status === 'rejected')
  if (failure?.status === 'rejected') loadError.value = errorMessage(failure.reason)
  loading.value = false
}

onMounted(load)
</script>

<template>
  <div class="space-y-6">
    <PageHeading
      eyebrow="ADMIN OVERVIEW"
      title="运营总览"
      description="实时汇总成交额、担保资金、三渠道库存流转与人工治理队列。"
    >
      <template #actions>
        <StatusPill :text="loadError ? '部分数据加载异常' : '实时账本汇总'" :tone="loadError ? 'warning' : 'success'" dot />
      </template>
    </PageHeading>

    <section class="grid grid-cols-2 gap-4 lg:grid-cols-4">
      <div v-for="m in metrics" :key="m.label" class="rounded-xl border border-slate-200/80 bg-white p-5">
        <span class="text-xs text-slate-500">{{ m.label }}</span>
        <p class="mt-2 font-mono text-2xl font-bold tabular-nums" :class="m.tone">{{ m.value }}</p>
        <p class="mt-1 text-[11px] text-slate-400">{{ m.note }}</p>
      </div>
    </section>

    <div class="grid gap-6 lg:grid-cols-12">
      <section class="rounded-xl border border-slate-200/80 bg-white p-5 lg:col-span-8">
        <div class="mb-3 flex items-center justify-between">
          <div>
            <h2 class="text-sm font-bold text-slate-900">近 14 日成交额趋势</h2>
            <p class="text-xs text-slate-500">基于已完成订单的真实每日聚合</p>
          </div>
          <TrendingUp :size="16" class="text-slate-400" />
        </div>
        <div v-if="reports?.trend?.length" class="h-64 w-full">
          <VChart :option="trendOption" autoresize />
        </div>
        <div v-else class="flex h-64 items-center justify-center text-xs text-slate-400">
          暂无已完成订单趋势数据
        </div>
      </section>

      <aside class="space-y-3 rounded-xl border border-slate-200/80 bg-white p-5 lg:col-span-4">
        <div class="flex items-center justify-between">
          <h2 class="text-sm font-bold text-slate-900">人工治理队列</h2>
          <StatusPill :text="`${pendingReviews + riskReviews + (reports?.summary.disputedOrders || 0)} 待处理`" tone="danger" />
        </div>
        <div class="space-y-2 text-xs">
          <RouterLink to="/admin/reviews" class="flex items-center justify-between rounded-lg border border-slate-100 bg-slate-50/70 p-3 hover:border-slate-300">
            <span class="flex items-center gap-2 font-medium text-slate-800"><ClipboardCheck :size="15" /> 商品审核队列</span>
            <span class="font-mono font-bold text-slate-900">{{ pendingReviews }}</span>
          </RouterLink>
          <RouterLink to="/admin/risk" class="flex items-center justify-between rounded-lg border border-slate-100 bg-slate-50/70 p-3 hover:border-slate-300">
            <span class="flex items-center gap-2 font-medium text-slate-800"><MessageSquareWarning :size="15" /> 聊天风控复核</span>
            <span class="font-mono font-bold text-slate-900">{{ riskReviews }}</span>
          </RouterLink>
          <RouterLink to="/admin/disputes" class="flex items-center justify-between rounded-lg border border-slate-100 bg-slate-50/70 p-3 hover:border-slate-300">
            <span class="flex items-center gap-2 font-medium text-slate-800"><ShieldAlert :size="15" /> 交易争议裁决</span>
            <span class="font-mono font-bold text-red-600">{{ reports?.summary.disputedOrders || 0 }}</span>
          </RouterLink>
          <RouterLink to="/admin/inventory" class="flex items-center justify-between rounded-lg border border-slate-100 bg-slate-50/70 p-3 hover:border-slate-300">
            <span class="flex items-center gap-2 font-medium text-slate-800"><Activity :size="15" /> 超时库存诊断</span>
            <ArrowRight :size="14" class="text-slate-400" />
          </RouterLink>
          <RouterLink to="/admin/finance" class="flex items-center justify-between rounded-lg border border-slate-100 bg-slate-50/70 p-3 hover:border-slate-300">
            <span class="flex items-center gap-2 font-medium text-slate-800"><WalletCards :size="15" /> 钱包账实对账</span>
            <ArrowRight :size="14" class="text-slate-400" />
          </RouterLink>
        </div>
      </aside>
    </div>

    <section class="rounded-xl border border-slate-200/80 bg-white p-5">
      <div class="mb-4 flex items-center justify-between">
        <div>
          <h2 class="text-sm font-bold text-slate-900">三渠道库存与降级转化</h2>
          <p class="text-xs text-slate-500">当前平台总订单 {{ reports?.summary.totalOrders || 0 }} 笔 · 注册样本用户 {{ users.length }} 位</p>
        </div>
        <StatusPill :text="`降级率 ${reports?.summary.downgradeRate || '0'}%`" tone="warning" />
      </div>
      <div class="grid gap-4 sm:grid-cols-3">
        <div v-for="ch in reports?.channels || []" :key="ch.channel" class="rounded-xl border border-slate-100 bg-slate-50/70 p-4">
          <span class="text-xs font-semibold text-slate-600">{{ channelLabel(ch.channel) }}</span>
          <p class="mt-2 font-mono text-2xl font-bold text-slate-900 tabular-nums">{{ ch.activeCount }} <span class="text-xs font-normal text-slate-400">在售</span></p>
          <p class="mt-1 font-mono text-[11px] text-slate-500">
            待开始 {{ ch.scheduledCount }} · 成交 {{ ch.soldCount }} · 流拍 {{ ch.unsoldCount }}
          </p>
        </div>
      </div>
    </section>
  </div>
</template>
