<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Bot, CheckCircle2, Sparkles } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import StatusPill from '@/components/StatusPill.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type { AiTaskVO, DisputeDetailVO } from '@/types/api'
import { formatFullDate, formatMoney, statusText } from '@/utils/format'

type ResolutionOutcome = 'BUYER_WINS' | 'SELLER_WINS' | 'BUYER_WITHDRAWS'

const route = useRoute()
const disputeId = String(route.params.disputeId)
const detail = ref<DisputeDetailVO | null>(null)
const loading = ref(true)
const submitting = ref(false)
const summarizing = ref(false)
const loadError = ref('')
const summaryMessage = ref('AI 只汇总争议证据，不预填或决定裁决方向。')
const summaryTask = ref<AiTaskVO | null>(null)
const confirmed = ref(false)
const form = reactive({ outcome: '' as ResolutionOutcome | '', resolution: '' })

const dispute = computed(() => detail.value?.dispute || null)
const isResolved = computed(() => dispute.value?.disputeStatus === 'RESOLVED')
const outcomes: Array<{ value: ResolutionOutcome; label: string; description: string }> = [
  { value: 'BUYER_WINS', label: '买家主张成立', description: '按资金规则退款并处置相关保证金。' },
  { value: 'SELLER_WINS', label: '卖家主张成立', description: '解除争议并按结算规则放款给卖家。' },
  { value: 'BUYER_WITHDRAWS', label: '买家撤回争议', description: '恢复正常履约与结算流程。' },
]

function formatDisputeSummary(raw?: string | null): string {
  if (!raw || !raw.trim()) return 'AI 只汇总争议证据，不预填或决定裁决方向。'
  try {
    const obj = JSON.parse(raw) as { timeline?: string; evidenceGaps?: string[]; recommendation?: string }
    const parts: string[] = []
    if (obj.timeline) parts.push(`【时间线】${obj.timeline}`)
    if (Array.isArray(obj.evidenceGaps) && obj.evidenceGaps.length) {
      parts.push(`【待核实证据】${obj.evidenceGaps.join('；')}`)
    }
    if (obj.recommendation) parts.push(`【整理建议】${obj.recommendation}`)
    if (parts.length) return parts.join('\n')
  } catch {
    // 非 JSON 原样展示
  }
  return raw.trim()
}

async function load(): Promise<void> {
  loading.value = true
  loadError.value = ''
  try {
    detail.value = await apiRequest<DisputeDetailVO>(`/admin/disputes/${disputeId}`)
    if (detail.value?.dispute?.orderId) {
      const summaries = await apiRequest<AiTaskVO[]>(
        `/ai/dispute-summaries?orderId=${detail.value.dispute.orderId}&limit=3`,
      ).catch(() => [])
      summaryTask.value = summaries[0] || null
      if (summaryTask.value?.status === 'SUCCEEDED' && summaryTask.value.outputSummary) {
        summaryMessage.value = formatDisputeSummary(summaryTask.value.outputSummary)
      }
    }
    form.outcome = ''
    form.resolution = ''
    confirmed.value = false
  } catch (error) {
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
    for (let i = 0; i < 25; i += 1) {
      await new Promise((resolve) => window.setTimeout(resolve, 1500))
      summaryTask.value = await apiRequest<AiTaskVO>(`/ai/tasks/${submitted.taskId}`)
      if (['SUCCEEDED', 'FAILED', 'FALLBACK'].includes(summaryTask.value.status)) break
    }
    if (summaryTask.value?.status === 'SUCCEEDED' && summaryTask.value.outputSummary) {
      summaryMessage.value = formatDisputeSummary(summaryTask.value.outputSummary)
    } else if (summaryTask.value && ['FAILED', 'FALLBACK'].includes(summaryTask.value.status)) {
      summaryMessage.value = `争议摘要生成暂不可用（${summaryTask.value.errorCode || '服务异常'}），请直接参考下方原始举证。`
    } else {
      summaryMessage.value = '摘要任务仍在处理中，稍后刷新即可查看。'
    }
  } catch (error) {
    summaryMessage.value = errorMessage(error)
  } finally {
    summarizing.value = false
  }
}

async function submitDecision(): Promise<void> {
  if (!dispute.value || submitting.value) return
  if (!form.outcome || !form.resolution.trim() || !confirmed.value) {
    ElMessage.warning('请选择结果、填写理由并勾选核对确认')
    return
  }
  try {
    await ElMessageBox.confirm('提交人工裁决将立即触发担保资金结算或退款，确认提交？', '确认人工裁决', {
      confirmButtonText: '确认提交',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  submitting.value = true
  try {
    await apiRequest<void>(`/admin/disputes/${dispute.value.id}/decisions`, {
      method: 'POST',
      body: JSON.stringify({ outcome: form.outcome, resolution: form.resolution.trim() }),
    })
    ElMessage.success('人工裁决已提交')
    await load()
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    submitting.value = false
  }
}

onMounted(load)
</script>

<template>
  <div v-if="dispute" class="space-y-6">
    <PageHeading eyebrow="DISPUTE ADJUDICATION" :title="dispute.listingTitle" :description="`订单 ${dispute.orderNo} · 争议 #${dispute.id}`">
      <template #actions>
        <StatusPill :text="isResolved ? '已完成裁决' : '等待裁决'" :tone="isResolved ? 'success' : 'danger'" />
        <RouterLink to="/admin/disputes" class="rounded-lg border border-slate-200 bg-white px-3 py-1.5 text-xs font-medium text-slate-700">返回列表</RouterLink>
      </template>
    </PageHeading>

    <div class="grid gap-6 lg:grid-cols-12">
      <div class="space-y-5 lg:col-span-8">
        <section class="space-y-3 rounded-xl border border-slate-200/80 bg-white p-5 text-xs">
          <h2 class="text-sm font-bold text-slate-900">证据与当事人</h2>
          <p class="text-slate-500">买家：{{ dispute.buyerName }} (#{{ dispute.buyerId }}) · 卖家：{{ dispute.sellerName }} (#{{ dispute.sellerId }})</p>
          <div class="rounded-lg bg-slate-50 p-3.5"><strong class="block text-slate-700">争议理由</strong><p class="mt-1 whitespace-pre-wrap text-slate-600">{{ dispute.reason }}</p></div>
          <div class="rounded-lg bg-slate-50 p-3.5"><strong class="block text-slate-700">证据材料</strong><p class="mt-1 whitespace-pre-wrap text-slate-600">{{ dispute.evidence || '未填写补充说明' }}</p></div>
        </section>

        <section v-if="!isResolved" class="space-y-4 rounded-xl border border-slate-200/80 bg-white p-5 text-xs">
          <h2 class="text-sm font-bold text-slate-900">人工裁决提交</h2>
          <div class="space-y-2">
            <label
              v-for="opt in outcomes"
              :key="opt.value"
              class="flex cursor-pointer items-start gap-2.5 rounded-lg border p-3"
              :class="form.outcome === opt.value ? 'border-slate-900 bg-slate-50' : 'border-slate-200'"
            >
              <input v-model="form.outcome" type="radio" :value="opt.value" class="mt-0.5" />
              <span><strong class="block text-slate-900">{{ opt.label }}</strong><span class="text-slate-500">{{ opt.description }}</span></span>
            </label>
          </div>
          <textarea v-model="form.resolution" rows="4" maxlength="2000" placeholder="说明证据采信与资金处置依据（写入审计日志）" class="w-full rounded-lg border border-slate-200 p-3 text-xs outline-none focus:border-slate-900" />
          <el-checkbox v-model="confirmed">我已核对订单状态、证据材料与平台担保金额</el-checkbox>
          <button
            type="button"
            :disabled="submitting || !form.outcome || !form.resolution.trim() || !confirmed"
            class="flex w-full items-center justify-center gap-1.5 rounded-lg bg-red-600 py-2.5 text-xs font-semibold text-white hover:bg-red-700 disabled:opacity-40"
            @click="submitDecision"
          >
            <CheckCircle2 :size="14" /> {{ submitting ? '提交中…' : '提交人工裁决' }}
          </button>
        </section>

        <section v-else class="rounded-xl border border-emerald-200 bg-emerald-50/60 p-5 text-xs">
          <h3 class="text-sm font-bold text-emerald-900">已归档裁决结论</h3>
          <p class="mt-2 whitespace-pre-wrap text-slate-700">{{ dispute.resolution }}</p>
          <span class="mt-2 block font-mono text-[11px] text-slate-500">{{ dispute.resolvedBy || '管理员' }} · {{ formatFullDate(dispute.resolvedAt) }}</span>
        </section>
      </div>

      <aside class="space-y-4 lg:col-span-4">
        <section class="space-y-2 rounded-xl border border-slate-200/80 bg-white p-5 text-xs">
          <h3 class="text-sm font-bold text-slate-900">资金预检</h3>
          <div class="flex justify-between py-1"><span class="text-slate-500">订单状态</span><b>{{ statusText(dispute.orderStatus) }}</b></div>
          <div class="flex justify-between py-1"><span class="text-slate-500">订单金额</span><b class="font-mono">{{ formatMoney(dispute.amount) }}</b></div>
          <div class="flex justify-between py-1"><span class="text-slate-500">担保余额</span><b class="font-mono text-red-600">{{ formatMoney(dispute.escrowAmount) }}</b></div>
        </section>

        <section class="space-y-3 rounded-xl border border-slate-200/80 bg-white p-5 text-xs">
          <div class="flex items-center justify-between">
            <span class="inline-flex items-center gap-1.5 text-sm font-bold text-slate-900"><Bot :size="15" /> AI 争议摘要</span>
            <Sparkles :size="14" class="text-red-600" />
          </div>
          <p class="whitespace-pre-wrap leading-relaxed text-slate-600">{{ summaryMessage }}</p>
          <button type="button" :disabled="summarizing" class="w-full rounded-lg bg-slate-900 py-2 text-xs font-semibold text-white" @click="generateSummary">
            {{ summarizing ? '生成中…' : '生成只读摘要' }}
          </button>
        </section>
      </aside>
    </div>
  </div>
  <EmptyState v-else-if="!loading" title="争议详情读取失败" :description="loadError || '请确认编号。'" />
</template>
