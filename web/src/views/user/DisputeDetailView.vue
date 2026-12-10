<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { Bot, ShieldAlert, Sparkles } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import StatusPill from '@/components/StatusPill.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type { AiTaskVO, DisputeDetailVO } from '@/types/api'
import { formatFullDate, formatMoney, statusText } from '@/utils/format'

const route = useRoute()
const orderId = String(route.params.id || route.query.orderId || '')
const detail = ref<DisputeDetailVO | null>(null)
const loading = ref(true)
const loadError = ref('')
const summaryTask = ref<AiTaskVO | null>(null)
const summaryMessage = ref('点击下方按钮，AI 将根据订单与双方提交的材料整理客观事实摘要。')
const summarizing = ref(false)

const dispute = computed(() => detail.value?.dispute || null)
const isResolved = computed(() => dispute.value?.disputeStatus === 'RESOLVED')

async function load(): Promise<void> {
  loading.value = true
  loadError.value = ''
  try {
    detail.value = await apiRequest<DisputeDetailVO>(`/disputes/${orderId}`)
  } catch (error) {
    detail.value = null
    loadError.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

async function generateSummary(): Promise<void> {
  if (!dispute.value || summarizing.value) return
  summarizing.value = true
  try {
    const submitted = await apiRequest<{ taskId: string }>('/ai/dispute-summaries', {
      method: 'POST',
      body: JSON.stringify({ orderId: dispute.value.orderId }),
    })
    for (let i = 0; i < 10; i += 1) {
      await new Promise((resolve) => window.setTimeout(resolve, 1000))
      summaryTask.value = await apiRequest<AiTaskVO>(`/ai/tasks/${submitted.taskId}`)
      if (['SUCCEEDED', 'FAILED', 'FALLBACK'].includes(summaryTask.value.status)) break
    }
    summaryMessage.value = summaryTask.value?.outputSummary || '摘要任务处理中或暂不可用。'
  } catch (error) {
    summaryMessage.value = errorMessage(error)
  } finally {
    summarizing.value = false
  }
}

onMounted(load)
</script>

<template>
  <div v-if="dispute" class="space-y-6">
    <PageHeading
      eyebrow="DISPUTE DETAIL"
      :title="dispute.listingTitle"
      :description="`订单 ${dispute.orderNo} · 发起于 ${formatFullDate(dispute.disputeOpenedAt)}`"
    >
      <template #actions>
        <StatusPill :text="isResolved ? '人工已裁决' : '等待人工裁决'" :tone="isResolved ? 'success' : 'warning'" />
        <RouterLink :to="`/orders/${dispute.orderId}`" class="rounded-lg border border-slate-200 bg-white px-3 py-1.5 text-xs font-medium text-slate-700">返回订单</RouterLink>
      </template>
    </PageHeading>

    <div class="flex items-center justify-between rounded-xl border border-amber-200 bg-amber-50/70 px-5 py-4 text-xs">
      <div class="flex items-center gap-3">
        <ShieldAlert :size="18" class="text-amber-700" />
        <div>
          <p class="font-bold text-slate-900">争议期间平台暂停向卖家结算</p>
          <p class="text-slate-600">所有裁决与资金流转必须由管理员人工确认并写入审计日志。</p>
        </div>
      </div>
      <div class="text-right">
        <span class="block text-slate-500">争议金额</span>
        <strong class="font-mono text-base font-bold text-slate-900 tabular-nums">{{ formatMoney(dispute.amount) }}</strong>
      </div>
    </div>

    <div class="grid gap-6 lg:grid-cols-12">
      <div class="space-y-5 lg:col-span-8">
        <section class="space-y-3 rounded-xl border border-slate-200/80 bg-white p-5 text-xs">
          <h2 class="text-sm font-bold text-slate-900">争议理由与证据</h2>
          <div class="rounded-lg bg-slate-50 p-3.5">
            <p class="font-semibold text-slate-700">争议原因</p>
            <p class="mt-1 whitespace-pre-wrap text-slate-600">{{ dispute.reason }}</p>
          </div>
          <div class="rounded-lg bg-slate-50 p-3.5">
            <p class="font-semibold text-slate-700">证据说明</p>
            <p class="mt-1 whitespace-pre-wrap text-slate-600">{{ dispute.evidence || '未提交补充说明' }}</p>
          </div>
        </section>

        <section class="rounded-xl border border-slate-200/80 bg-white p-5">
          <h2 class="mb-4 text-sm font-bold text-slate-900">交易时间线</h2>
          <ol class="space-y-3 border-l-2 border-slate-200 pl-4 text-xs">
            <li v-for="item in detail?.timeline" :key="`${item.type}-${item.occurredAt}`">
              <p class="font-semibold text-slate-900">{{ item.title }}</p>
              <p class="text-slate-500">{{ item.detail }}</p>
              <span class="font-mono text-[10px] text-slate-400">{{ formatFullDate(item.occurredAt) }}</span>
            </li>
          </ol>
        </section>
      </div>

      <aside class="space-y-4 lg:col-span-4">
        <section class="space-y-2 rounded-xl border border-slate-200/80 bg-white p-5 text-xs">
          <h3 class="text-sm font-bold text-slate-900">资金与结果</h3>
          <div class="flex justify-between py-1"><span class="text-slate-500">订单状态</span><b>{{ statusText(dispute.orderStatus) }}</b></div>
          <div class="flex justify-between py-1"><span class="text-slate-500">担保金额</span><b class="font-mono">{{ formatMoney(dispute.escrowAmount) }}</b></div>
          <div class="flex justify-between py-1"><span class="text-slate-500">裁决结果</span><b>{{ dispute.resolution || '待裁决' }}</b></div>
        </section>

        <section class="space-y-3 rounded-xl border border-slate-200/80 bg-white p-5 text-xs">
          <div class="flex items-center justify-between">
            <span class="inline-flex items-center gap-1.5 text-sm font-bold text-slate-900"><Bot :size="15" /> AI 交易事实摘要</span>
            <Sparkles :size="14" class="text-red-600" />
          </div>
          <p class="whitespace-pre-wrap leading-relaxed text-slate-600">{{ summaryMessage }}</p>
          <button type="button" :disabled="summarizing" class="w-full rounded-lg bg-slate-900 py-2 text-xs font-semibold text-white hover:bg-slate-800 disabled:opacity-50" @click="generateSummary">
            {{ summarizing ? '整理中…' : '整理交易摘要' }}
          </button>
        </section>
      </aside>
    </div>
  </div>
  <EmptyState v-else-if="!loading" title="争议详情读取失败" :description="loadError || '请确认争议归属。'" />
</template>
