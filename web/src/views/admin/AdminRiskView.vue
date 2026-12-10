<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Ban, CheckCircle2, MessageSquareWarning, Search, TriangleAlert, UserRoundX } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import StatusPill from '@/components/StatusPill.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type { CursorPage, RiskEventVO } from '@/types/api'
import { formatDateTime, statusText } from '@/utils/format'

type DispositionAction = 'MARK_FALSE_POSITIVE' | 'RECORD_REMINDER' | 'RESTRICT_ACCOUNT' | 'DISABLE_ACCOUNT'

const loading = ref(true)
const loadError = ref('')
const events = ref<RiskEventVO[]>([])
const selectedId = ref('')
const search = ref('')
const riskFilter = ref('全部')
const dispositionVisible = ref(false)
const submitting = ref(false)
const actionError = ref('')
const disposition = reactive({ action: '' as DispositionAction | '', reason: '', confirmed: false })

const actions: Array<{ value: DispositionAction; label: string; description: string; icon: typeof Ban; danger?: boolean }> = [
  { value: 'MARK_FALSE_POSITIVE', label: '标记误报', description: '不构成交易风险并关闭复核任务。', icon: CheckCircle2 },
  { value: 'RECORD_REMINDER', label: '记录人工提醒', description: '记录已人工提醒并留档。', icon: MessageSquareWarning },
  { value: 'RESTRICT_ACCOUNT', label: '限制账号', description: '限制发送者交易与登录权限。', icon: TriangleAlert, danger: true },
  { value: 'DISABLE_ACCOUNT', label: '停用账号', description: '用于证据明确的严重风险。', icon: UserRoundX, danger: true },
]

const selected = computed(() => events.value.find((e) => e.id === selectedId.value) || events.value[0] || null)
const visible = computed(() =>
  events.value.filter((e) => {
    const textMatch = `${e.id}${e.messageId}${e.categories}${e.evidenceSummary}`.toLowerCase().includes(search.value.trim().toLowerCase())
    const riskMatch = riskFilter.value === '全部' || statusText(e.riskLevel) === riskFilter.value
    return textMatch && riskMatch
  }),
)
const selectedAction = computed(() => actions.find((a) => a.value === disposition.action) || null)

async function load(): Promise<void> {
  loading.value = true
  loadError.value = ''
  try {
    const page = await apiRequest<CursorPage<RiskEventVO>>('/admin/risk-events?limit=100')
    events.value = page.items
    selectedId.value = page.items[0]?.id || ''
  } catch (error) {
    loadError.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

function openDisposition(action: DispositionAction): void {
  disposition.action = action
  disposition.reason = ''
  disposition.confirmed = false
  actionError.value = ''
  dispositionVisible.value = true
}

async function submitDisposition(): Promise<void> {
  if (!selected.value || !disposition.action || submitting.value) return
  if (!disposition.reason.trim() || !disposition.confirmed) {
    ElMessage.warning('请填写处置理由并勾选确认')
    return
  }
  try {
    await ElMessageBox.confirm('该人工处置将立即写入审计日志，确认提交？', '确认人工处置', {
      confirmButtonText: '确认',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  submitting.value = true
  try {
    await apiRequest<void>(`/admin/risk-events/${selected.value.messageId}/dispositions`, {
      method: 'POST',
      body: JSON.stringify({ action: disposition.action, reason: disposition.reason.trim() }),
    })
    dispositionVisible.value = false
    ElMessage.success('人工处置已记录')
    await load()
  } catch (error) {
    actionError.value = errorMessage(error)
  } finally {
    submitting.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="space-y-5">
    <PageHeading eyebrow="CHAT RISK" title="聊天风险处置" description="AI 仅生成风控分类与证据摘要，所有限制/停用操作必须由管理员人工确认。">
      <template #actions><StatusPill text="AI 自动处罚: 0" tone="success" /></template>
    </PageHeading>

    <div class="flex flex-wrap items-center justify-between gap-3">
      <div class="flex gap-1.5">
        <button
          v-for="item in ['全部', '高风险', '中风险']"
          :key="item"
          type="button"
          class="rounded-full px-3 py-1 text-xs font-medium"
          :class="riskFilter === item ? 'bg-slate-900 text-white' : 'border border-slate-200 bg-white text-slate-600'"
          @click="riskFilter = item"
        >
          {{ item }}
        </button>
      </div>
      <label class="relative">
        <Search :size="14" class="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-slate-400" />
        <input v-model="search" placeholder="搜索消息或分类" class="h-8 w-52 rounded-lg border border-slate-200 bg-white pr-3 pl-8 text-xs outline-none focus:border-slate-900" />
      </label>
    </div>

    <div class="grid gap-6 lg:grid-cols-12">
      <section class="overflow-hidden rounded-xl border border-slate-200/80 bg-white lg:col-span-8">
        <div class="overflow-x-auto">
          <table class="w-full text-left text-xs">
            <thead class="border-b border-slate-100 bg-slate-50 text-slate-500">
              <tr>
                <th class="px-4 py-3 font-medium">事件</th>
                <th class="px-4 py-3 font-medium">分类</th>
                <th class="px-4 py-3 font-medium">证据摘要</th>
                <th class="px-4 py-3 font-medium">时间</th>
              </tr>
            </thead>
            <tbody class="divide-y divide-slate-100">
              <tr
                v-for="ev in visible"
                :key="ev.id"
                class="cursor-pointer hover:bg-slate-50"
                :class="selected?.id === ev.id ? 'bg-slate-100/80' : ''"
                @click="selectedId = ev.id"
              >
                <td class="px-4 py-3 font-mono text-slate-600">{{ ev.id }}</td>
                <td class="px-4 py-3"><StatusPill :text="ev.categories" :tone="ev.riskLevel === 'HIGH' ? 'danger' : 'warning'" /></td>
                <td class="max-w-xs truncate px-4 py-3 text-slate-700">{{ ev.evidenceSummary }}</td>
                <td class="px-4 py-3 font-mono text-[11px] text-slate-400">{{ formatDateTime(ev.occurredAt) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <EmptyState v-if="!visible.length && !loading" title="暂无待处置风控事件" :description="loadError || '已处置事件均留存审计记录。'" />
      </section>

      <aside v-if="selected" class="space-y-3 rounded-xl border border-slate-200/80 bg-white p-5 text-xs lg:col-span-4">
        <div class="flex items-center justify-between border-b border-slate-100 pb-3">
          <h3 class="text-sm font-bold text-slate-900">风险上下文</h3>
          <StatusPill :text="statusText(selected.riskLevel)" :tone="selected.riskLevel === 'HIGH' ? 'danger' : 'warning'" />
        </div>
        <div class="rounded-lg bg-slate-50 p-3.5 leading-relaxed text-slate-700">
          <p>{{ selected.evidenceSummary }}</p>
          <span class="mt-1.5 block font-mono text-[11px] text-slate-400">消息 #{{ selected.messageId }} · {{ selected.categories }}</span>
        </div>
        <div class="space-y-2 pt-2">
          <button
            v-for="act in actions"
            :key="act.value"
            type="button"
            class="flex w-full items-start gap-2.5 rounded-lg border p-3 text-left transition-colors"
            :class="act.danger ? 'border-red-200 hover:bg-red-50/70' : 'border-slate-200 hover:border-slate-900'"
            @click="openDisposition(act.value)"
          >
            <component :is="act.icon" :size="15" class="mt-0.5 shrink-0" :class="act.danger ? 'text-red-600' : 'text-slate-700'" />
            <span>
              <strong class="block text-slate-900">{{ act.label }}</strong>
              <span class="text-[11px] text-slate-500">{{ act.description }}</span>
            </span>
          </button>
        </div>
      </aside>
    </div>

    <ElDialog v-model="dispositionVisible" :title="selectedAction?.label || '人工处置'" width="480px">
      <div class="space-y-3 text-xs">
        <p class="text-slate-600">{{ selectedAction?.description }}</p>
        <textarea v-model="disposition.reason" rows="4" maxlength="1000" placeholder="填写人工处置理由" class="w-full rounded-lg border border-slate-200 p-3 text-xs" />
        <el-checkbox v-model="disposition.confirmed">我已查看风险上下文并确认由本人提交该处置</el-checkbox>
        <p v-if="actionError" class="text-red-600">{{ actionError }}</p>
      </div>
      <template #footer>
        <button type="button" class="mr-2 rounded-lg border border-slate-200 px-4 py-2 text-xs" @click="dispositionVisible = false">取消</button>
        <button type="button" :disabled="submitting || !disposition.reason.trim() || !disposition.confirmed" class="rounded-lg bg-red-600 px-4 py-2 text-xs font-semibold text-white disabled:opacity-40" @click="submitDisposition">
          提交人工处置
        </button>
      </template>
    </ElDialog>
  </div>
</template>
