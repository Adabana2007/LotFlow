<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { use } from 'echarts/core'
import { CanvasRenderer } from 'echarts/renderers'
import { BarChart } from 'echarts/charts'
import { GridComponent, LegendComponent, TooltipComponent } from 'echarts/components'
import VChart from 'vue-echarts'
import { Bot, Search, ShieldCheck } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import StatusPill from '@/components/StatusPill.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type { AiTaskVO, AiUsageSummaryVO, CursorPage } from '@/types/api'
import { aiTaskTypeText, formatFullDate, statusText } from '@/utils/format'

use([CanvasRenderer, BarChart, GridComponent, TooltipComponent, LegendComponent])

const loading = ref(true)
const loadError = ref('')
const rows = ref<AiTaskVO[]>([])
const usage = ref<AiUsageSummaryVO | null>(null)
const selectedId = ref('')
const search = ref('')
const statusFilter = ref('全部')
const statuses = ['全部', '已完成', '失败', '降级完成']

const current = computed(() => rows.value.find((row) => row.id === selectedId.value) || rows.value[0] || null)
const visible = computed(() =>
  rows.value.filter((row) => {
    const kw = search.value.trim().toLowerCase()
    const matchText = !kw || `${row.id}${row.taskType}${row.modelName}${row.traceId}${row.errorCode}`.toLowerCase().includes(kw)
    return matchText && (statusFilter.value === '全部' || statusText(row.status) === statusFilter.value)
  }),
)

const successRate = computed(() => {
  const t = usage.value?.totals
  if (!t?.totalCalls) return '—'
  return `${((t.succeededCalls / t.totalCalls) * 100).toFixed(1)}%`
})

const modelTokensChartOption = computed(() => {
  const models = usage.value?.models || []
  return {
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
    legend: { top: 0, textStyle: { fontSize: 11, color: '#64748b' } },
    grid: { top: 32, right: 16, bottom: 28, left: 56 },
    xAxis: {
      type: 'category',
      data: models.map((m) => m.modelName || 'unknown'),
      axisLabel: { color: '#64748b', fontSize: 11 },
    },
    yAxis: {
      type: 'value',
      splitLine: { lineStyle: { color: '#f1f5f9' } },
      axisLabel: { color: '#64748b', fontSize: 11 },
    },
    series: [
      { name: '输入用量', type: 'bar', stack: 'tok', itemStyle: { color: '#0f172a' }, data: models.map((m) => m.promptTokens) },
      { name: '输出用量', type: 'bar', stack: 'tok', itemStyle: { color: '#059669' }, data: models.map((m) => m.completionTokens) },
    ],
  }
})

const modelLatencyChartOption = computed(() => {
  const models = usage.value?.models || []
  return {
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
    grid: { top: 20, right: 16, bottom: 28, left: 52 },
    xAxis: {
      type: 'category',
      data: models.map((m) => m.modelName || 'unknown'),
      axisLabel: { color: '#64748b', fontSize: 11 },
    },
    yAxis: {
      type: 'value',
      name: 'ms',
      splitLine: { lineStyle: { color: '#f1f5f9' } },
      axisLabel: { color: '#64748b', fontSize: 11 },
    },
    series: [
      {
        name: '平均延迟 (ms)',
        type: 'bar',
        barMaxWidth: 36,
        itemStyle: { color: '#d97706', borderRadius: [6, 6, 0, 0] },
        data: models.map((m) => m.averageLatencyMs ?? 0),
      },
    ],
  }
})

function tokenText(value?: number | null): string {
  return value === null || value === undefined ? '—' : value.toLocaleString('zh-CN')
}

async function load(): Promise<void> {
  loading.value = true
  loadError.value = ''
  try {
    const [page, summary] = await Promise.all([
      apiRequest<CursorPage<AiTaskVO>>('/admin/ai-call-logs?limit=100'),
      apiRequest<AiUsageSummaryVO>('/admin/ai/usage'),
    ])
    rows.value = page.items
    usage.value = summary
    selectedId.value = page.items[0]?.id || ''
  } catch (error) {
    loadError.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="space-y-6">
    <PageHeading
      eyebrow="AI AUDIT"
      title="AI 使用与成本审计"
      description="按模型统计调用次数、用量消耗、响应速度与请求记录。"
    >
      <template #actions><StatusPill text="运行正常" tone="success" dot /></template>
    </PageHeading>

    <div class="grid grid-cols-2 gap-4 lg:grid-cols-4">
      <div class="rounded-xl border border-slate-200/80 bg-white p-4">
        <span class="text-xs text-slate-500">调用总量</span>
        <p class="mt-1 font-mono text-2xl font-bold text-slate-900 tabular-nums">{{ usage?.totals.totalCalls || 0 }}</p>
      </div>
      <div class="rounded-xl border border-slate-200/80 bg-white p-4">
        <span class="text-xs text-slate-500">调用成功率</span>
        <p class="mt-1 font-mono text-2xl font-bold text-emerald-700 tabular-nums">{{ successRate }}</p>
      </div>
      <div class="rounded-xl border border-slate-200/80 bg-white p-4">
        <span class="text-xs text-slate-500">累计用量</span>
        <p class="mt-1 font-mono text-2xl font-bold text-slate-900 tabular-nums">
          {{ tokenText((usage?.totals.promptTokens || 0) + (usage?.totals.completionTokens || 0)) }}
        </p>
      </div>
      <div class="rounded-xl border border-slate-200/80 bg-white p-4">
        <span class="text-xs text-slate-500">平均延迟</span>
        <p class="mt-1 font-mono text-2xl font-bold text-amber-700 tabular-nums">
          {{ usage?.totals.averageLatencyMs ? `${usage.totals.averageLatencyMs} ms` : '—' }}
        </p>
      </div>
    </div>

    <!-- ECharts 可视化 -->
    <div v-if="usage?.models?.length" class="grid gap-6 lg:grid-cols-2">
      <section class="rounded-xl border border-slate-200/80 bg-white p-5">
        <h2 class="mb-3 text-sm font-bold text-slate-900">分模型用量分布（输入 / 输出）</h2>
        <div class="h-56 w-full"><VChart :option="modelTokensChartOption" autoresize /></div>
      </section>
      <section class="rounded-xl border border-slate-200/80 bg-white p-5">
        <h2 class="mb-3 text-sm font-bold text-slate-900">分模型平均响应延迟 (ms)</h2>
        <div class="h-56 w-full"><VChart :option="modelLatencyChartOption" autoresize /></div>
      </section>
    </div>

    <div class="flex flex-wrap items-center justify-between gap-3">
      <div class="flex gap-1.5">
        <button
          v-for="item in statuses"
          :key="item"
          type="button"
          class="rounded-full px-3 py-1 text-xs font-medium"
          :class="statusFilter === item ? 'bg-slate-900 text-white' : 'border border-slate-200 bg-white text-slate-600'"
          @click="statusFilter = item"
        >
          {{ item }}
        </button>
      </div>
      <label class="relative">
        <Search :size="14" class="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-slate-400" />
        <input v-model="search" placeholder="搜索模型、任务或请求编号" class="h-8 w-56 rounded-lg border border-slate-200 bg-white pr-3 pl-8 text-xs outline-none focus:border-slate-900" />
      </label>
    </div>

    <div class="grid gap-6 lg:grid-cols-12">
      <section class="overflow-hidden rounded-xl border border-slate-200/80 bg-white lg:col-span-8">
        <div class="overflow-x-auto">
          <table class="w-full text-left text-xs">
            <thead class="border-b border-slate-100 bg-slate-50 text-slate-500">
              <tr>
                <th class="px-4 py-3 font-medium">任务 ID</th>
                <th class="px-4 py-3 font-medium">类型</th>
                <th class="px-4 py-3 font-medium">模型</th>
                <th class="px-4 py-3 font-medium">用量</th>
                <th class="px-4 py-3 font-medium">延迟</th>
                <th class="px-4 py-3 font-medium">状态</th>
              </tr>
            </thead>
            <tbody class="divide-y divide-slate-100">
              <tr
                v-for="row in visible"
                :key="row.id"
                class="cursor-pointer transition-colors hover:bg-slate-50"
                :class="current?.id === row.id ? 'bg-slate-100/80' : ''"
                @click="selectedId = row.id"
              >
                <td class="px-4 py-3 font-mono text-slate-600">{{ row.id }}</td>
                <td class="px-4 py-3 font-medium text-slate-900">{{ aiTaskTypeText(row.taskType) }}</td>
                <td class="px-4 py-3 font-mono text-[11px] text-slate-600">{{ row.modelName || '—' }}</td>
                <td class="px-4 py-3 font-mono tabular-nums text-slate-700">{{ tokenText((row.promptTokens || 0) + (row.completionTokens || 0)) }}</td>
                <td class="px-4 py-3 font-mono tabular-nums text-slate-600">{{ row.latencyMs ? `${row.latencyMs}ms` : '—' }}</td>
                <td class="px-4 py-3">
                  <StatusPill :text="statusText(row.status)" :tone="row.status === 'FAILED' ? 'danger' : row.status === 'FALLBACK' ? 'warning' : 'success'" />
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <EmptyState v-if="!visible.length && !loading" title="暂无调用日志" :description="loadError || '触发 AI 助手或草稿生成后会记录于此。'" />
      </section>

      <aside v-if="current" class="space-y-3 rounded-xl border border-slate-200/80 bg-white p-5 text-xs lg:col-span-4">
        <div class="flex items-center justify-between border-b border-slate-100 pb-3">
          <span class="inline-flex items-center gap-1.5 text-sm font-bold text-slate-900"><Bot :size="15" /> 调用详情</span>
          <StatusPill :text="statusText(current.status)" :tone="current.status === 'FAILED' ? 'danger' : 'success'" />
        </div>
        <dl class="space-y-2">
          <div class="flex justify-between"><dt class="text-slate-400">任务编号</dt><dd class="font-mono font-semibold">{{ current.id }}</dd></div>
          <div class="flex justify-between"><dt class="text-slate-400">模型</dt><dd class="font-mono">{{ current.modelName || '—' }}</dd></div>
          <div class="flex justify-between"><dt class="text-slate-400">模板版本</dt><dd class="font-mono">{{ current.promptVersion || '—' }}</dd></div>
          <div class="flex justify-between"><dt class="text-slate-400">输入 / 输出</dt><dd class="font-mono">{{ tokenText(current.promptTokens) }} / {{ tokenText(current.completionTokens) }}</dd></div>
          <div class="flex justify-between"><dt class="text-slate-400">延迟</dt><dd class="font-mono">{{ current.latencyMs ? `${current.latencyMs} ms` : '—' }}</dd></div>
          <div class="flex justify-between"><dt class="text-slate-400">追踪编号</dt><dd class="max-w-[160px] truncate font-mono text-[11px]">{{ current.traceId || '—' }}</dd></div>
          <div class="flex justify-between"><dt class="text-slate-400">时间</dt><dd class="font-mono text-[11px]">{{ formatFullDate(current.createdAt) }}</dd></div>
          <div v-if="current.errorCode" class="rounded-lg bg-red-50 p-2 text-red-700">错误码：{{ current.errorCode }}</div>
        </dl>
        <div class="flex items-start gap-1.5 rounded-lg bg-slate-50 p-3 text-[11px] text-slate-500">
          <ShieldCheck :size="14" class="mt-0.5 shrink-0 text-emerald-600" />
          <span>不落盘用户隐私正文，AI 调用记录仅作可观测与治理审计。</span>
        </div>
      </aside>
    </div>
  </div>
</template>
