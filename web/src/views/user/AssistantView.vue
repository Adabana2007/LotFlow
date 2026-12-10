<script setup lang="ts">
import { nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  BookOpen,
  Bot,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  Clock,
  Cpu,
  History,
  MessageSquarePlus,
  PanelLeftClose,
  PanelLeftOpen,
  Send,
  ShieldAlert,
  Sparkles,
  Square,
  X,
  XCircle,
  Zap,
} from 'lucide-vue-next'
import StatusPill from '@/components/StatusPill.vue'
import { apiRequest, errorMessage } from '@/api/client'
import { streamAssistantQuestion } from '@/api/sse'
import type {
  AiApprovalPending,
  AiApprovalResultVO,
  AiCitationItem,
  AiConversationVO,
  AiMessageVO,
  AiTraceStep,
} from '@/types/api'
import { renderCopilotMarkdown } from '@/utils/markdown'
import { formatDateTime } from '@/utils/format'

interface LocalMessage {
  id: string
  role: 'USER' | 'ASSISTANT'
  content: string
  intent?: string | null
  steps: AiTraceStep[]
  citations: AiCitationItem[]
  pending?: AiApprovalPending | null
  streaming?: boolean
  modelName?: string | null
  promptTokens?: number | null
  completionTokens?: number | null
  latencyMs?: number | null
  cacheHit?: boolean
  traceId?: string | null
  stepsExpanded?: boolean
  createdAt?: string
}

const route = useRoute()
const sidebarOpen = ref(true)
const loadingHistory = ref(false)
const loadingMessages = ref(false)
const conversations = ref<AiConversationVO[]>([])
const activeThreadId = ref<string | null>(null)
const messages = ref<LocalMessage[]>([])
const input = ref('')
const streaming = ref(false)
const approvingId = ref<string | null>(null)
const streamContainer = ref<HTMLElement | null>(null)

// 右侧规则溯源抽屉状态
const drawerCitations = ref<AiCitationItem[]>([])
const activeCitationKey = ref<string>('')
const drawerOpen = ref(false)

let abortController: AbortController | null = null

const intentLabels: Record<string, string> = {
  rule_qa: '平台规则问答',
  price_consult: '定价与估值建议',
  my_data: '个人交易查询',
  trade_action: '操作确认',
  out_of_scope: '范围外提示',
}

const starterPrompts = [
  {
    tag: '规则问答',
    title: '拍中后超时未付款，保证金怎么处理？',
    prompt: '如果拍中后买家超时未付款，保证金怎么处理？会不会赔付给卖家？',
  },
  {
    tag: '我的账户',
    title: '查一下我的余额和在售物品',
    prompt: '帮我查一下我当前可用余额、冻结金额以及我正在出售的商品。',
  },
  {
    tag: '竞拍与转售',
    title: '延拍规则和未拍出自动转秒杀怎么算？',
    prompt: '拍卖最后两分钟出价会延长多久？未拍出后怎么自动进入 24 小时限时秒杀？',
  },
  {
    tag: '快捷操作',
    title: '帮我调整草稿商品的起拍价',
    prompt: '请帮我把我的草稿商品起拍价调整为 880 元（需我本人确认后生效）',
  },
]

function friendlyRuleSource(sourcePath?: string | null): string {
  if (!sourcePath) return '《LotFlow 平台交易规则》'
  const lower = sourcePath.toLowerCase()
  if (lower.includes('deposit') || lower.includes('fee') || lower.includes('settlement')) {
    return '《平台保证金与结算说明》'
  }
  if (lower.includes('auction') || lower.includes('bid')) {
    return '《实时竞拍与延拍规则》'
  }
  if (lower.includes('seckill') || lower.includes('shop') || lower.includes('downgrade') || lower.includes('channel')) {
    return '《限时秒杀与一口价转售说明》'
  }
  if (lower.includes('dispute') || lower.includes('order') || lower.includes('fulfill') || lower.includes('ship')) {
    return '《担保交易与售后保障规则》'
  }
  if (lower.includes('prohibit') || lower.includes('review') || lower.includes('listing')) {
    return '《商品发布与审核规范》'
  }
  if (lower.includes('credit') || lower.includes('risk') || lower.includes('chat')) {
    return '《账户信用与交易安全须知》'
  }
  return '《LotFlow 平台交易规则》'
}

async function scrollToBottom(): Promise<void> {
  await nextTick()
  if (streamContainer.value) {
    streamContainer.value.scrollTop = streamContainer.value.scrollHeight
  }
}

async function loadConversations(): Promise<void> {
  loadingHistory.value = true
  try {
    conversations.value = await apiRequest<AiConversationVO[]>('/ai/assistant/conversations?limit=30')
  } catch {
    conversations.value = []
  } finally {
    loadingHistory.value = false
  }
}

async function selectThread(threadId: string): Promise<void> {
  if (streaming.value) stopStreaming()
  activeThreadId.value = threadId
  loadingMessages.value = true
  drawerOpen.value = false
  try {
    const rows = await apiRequest<AiMessageVO[]>(`/ai/assistant/conversations/${encodeURIComponent(threadId)}/messages`)
    messages.value = rows.map((row) => ({
      id: row.id,
      role: row.role === 'USER' ? 'USER' : 'ASSISTANT',
      content: row.content,
      intent: row.intent,
      steps: Array.isArray(row.traceSteps) ? row.traceSteps : [],
      citations: Array.isArray(row.citations) ? row.citations : [],
      modelName: row.modelName,
      promptTokens: row.promptTokens,
      completionTokens: row.completionTokens,
      latencyMs: row.latencyMs,
      cacheHit: row.cacheHit,
      traceId: row.traceId,
      stepsExpanded: false,
      createdAt: row.createdAt,
    }))
    await scrollToBottom()
  } catch (cause) {
    ElMessage.error(errorMessage(cause))
  } finally {
    loadingMessages.value = false
  }
}

function startNewChat(): void {
  if (streaming.value) stopStreaming()
  activeThreadId.value = null
  messages.value = []
  drawerOpen.value = false
  drawerCitations.value = []
}

function stopStreaming(): void {
  if (abortController) {
    abortController.abort()
    abortController = null
  }
  streaming.value = false
  const last = messages.value.at(-1)
  if (last?.streaming) {
    last.streaming = false
    if (!last.content) last.content = '已手动停止生成。'
  }
}

async function sendQuestion(preset?: string): Promise<void> {
  const question = (preset ?? input.value).trim()
  if (!question || streaming.value) return
  input.value = ''

  const userMsg: LocalMessage = {
    id: `u-${Date.now()}`,
    role: 'USER',
    content: question,
    steps: [],
    citations: [],
    createdAt: new Date().toISOString(),
  }

  const assistantMsg: LocalMessage = {
    id: `a-${Date.now() + 1}`,
    role: 'ASSISTANT',
    content: '',
    steps: [],
    citations: [],
    streaming: true,
    stepsExpanded: true,
    createdAt: new Date().toISOString(),
  }

  messages.value.push(userMsg, assistantMsg)
  streaming.value = true
  await scrollToBottom()

  abortController = new AbortController()
  const target = messages.value[messages.value.length - 1]!

  await streamAssistantQuestion(
    { question, threadId: activeThreadId.value },
    {
      onRoute: ({ intent, threadId }) => {
        target.intent = intent
        if (threadId) activeThreadId.value = threadId
      },
      onStep: (step) => {
        target.steps.push(step)
        void scrollToBottom()
      },
      onToken: (delta) => {
        target.content += delta
        void scrollToBottom()
      },
      onCitation: (items) => {
        target.citations = items
      },
      onInterrupt: (pending) => {
        target.pending = pending
        if (pending.threadId) activeThreadId.value = pending.threadId
        void scrollToBottom()
      },
      onDone: (done) => {
        target.streaming = false
        target.stepsExpanded = false
        if (done.threadId) activeThreadId.value = done.threadId
        if (done.intent) target.intent = done.intent
        if (done.meta) {
          target.modelName = done.meta.model
          target.promptTokens = done.meta.promptTokens
          target.completionTokens = done.meta.completionTokens
          target.latencyMs = done.meta.latencyMs
          target.cacheHit = Boolean(done.meta.cacheHit)
          target.traceId = done.meta.traceId
        }
        streaming.value = false
        abortController = null
        void loadConversations()
      },
      onError: (message) => {
        target.streaming = false
        target.content = target.content
          ? `${target.content}\n\n> 请求中断：${message}`
          : `请求未能完成：${message}`
        streaming.value = false
        abortController = null
      },
    },
    abortController.signal,
  )
}

async function resolveApproval(msg: LocalMessage, approved: boolean): Promise<void> {
  if (!msg.pending || approvingId.value) return
  const threadId = msg.pending.threadId || activeThreadId.value
  if (!threadId) return
  approvingId.value = msg.id
  try {
    const result = await apiRequest<AiApprovalResultVO>(`/ai/assistant/approvals/${encodeURIComponent(threadId)}`, {
      method: 'POST',
      body: JSON.stringify({
        approved,
        reason: approved ? '用户通过 AI 助手卡片确认执行' : '用户取消本次操作',
      }),
    })
    msg.pending = {
      ...msg.pending,
      status: approved ? 'EXECUTED' : 'REJECTED',
      resultSummary: result.summary,
    }
    ElMessage.success(approved ? '操作已确认并生效' : '已取消本次操作')
    await loadConversations()
  } catch (cause) {
    ElMessage.error(errorMessage(cause))
  } finally {
    approvingId.value = null
  }
}

function handleMarkdownClick(event: MouseEvent, msg: LocalMessage): void {
  const target = event.target as HTMLElement | null
  const button = target?.closest<HTMLElement>('[data-citation-key]')
  if (!button) return
  const key = button.dataset.citationKey || ''
  openCitationDrawer(msg.citations, key)
}

function citationBadge(item: AiCitationItem): string {
  return item.code || item.key || 'K1'
}

function formatCitationExcerpt(excerpt?: string | null): string {
  if (!excerpt) return ''
  return excerpt
    .replace(/^【[^】]+】\s*/g, '')
    .replace(/^#{1,6}\s+/gm, '')
    .replace(/`([^`]+)`/g, '$1')
    .replace(/\n{3,}/g, '\n\n')
    .trim()
}

function openCitationDrawer(citations: AiCitationItem[], key = ''): void {
  if (!citations.length) return
  drawerCitations.value = citations
  activeCitationKey.value = key || citationBadge(citations[0]!)
  drawerOpen.value = true
}

onMounted(async () => {
  await loadConversations()
  const initialPrompt = String(route.query.prompt || '').trim()
  if (initialPrompt) {
    void sendQuestion(initialPrompt)
  }
})

onBeforeUnmount(stopStreaming)
</script>

<template>
  <div class="flex h-[calc(100vh-60px)] overflow-hidden bg-white">
    <!-- 左侧历史会话栏 -->
    <aside
      v-if="sidebarOpen"
      class="hidden w-64 shrink-0 flex-col border-r border-slate-200 bg-slate-50/70 md:flex"
    >
      <div class="flex items-center justify-between border-b border-slate-200/80 px-4 py-3.5">
        <span class="inline-flex items-center gap-1.5 text-xs font-bold text-slate-800">
          <History :size="14" /> 对话历史
        </span>
        <button
          type="button"
          class="inline-flex items-center gap-1 rounded-lg bg-slate-900 px-2.5 py-1.5 text-[11px] font-semibold text-white transition-colors hover:bg-slate-800"
          @click="startNewChat"
        >
          <MessageSquarePlus :size="13" /> 新对话
        </button>
      </div>

      <div class="flex-1 space-y-1 overflow-y-auto p-2.5">
        <div v-if="loadingHistory" class="space-y-2 p-2">
          <div v-for="n in 4" :key="n" class="h-11 animate-pulse rounded-lg bg-slate-200/70" />
        </div>
        <button
          v-for="conv in conversations"
          :key="conv.threadId"
          type="button"
          class="w-full rounded-lg px-3 py-2.5 text-left transition-colors"
          :class="
            activeThreadId === conv.threadId
              ? 'bg-slate-900 text-white'
              : 'text-slate-700 hover:bg-slate-200/60'
          "
          @click="selectThread(conv.threadId)"
        >
          <p class="truncate text-xs font-semibold">{{ conv.title }}</p>
          <div class="mt-1 flex items-center justify-between text-[10px]" :class="activeThreadId === conv.threadId ? 'text-slate-300' : 'text-slate-400'">
            <span>{{ conv.lastIntent ? (intentLabels[conv.lastIntent] || conv.lastIntent) : '多轮对话' }}</span>
            <span class="font-mono tabular-nums">{{ formatDateTime(conv.lastMessageAt || conv.createdAt) }}</span>
          </div>
        </button>
        <p v-if="!loadingHistory && !conversations.length" class="px-3 py-8 text-center text-xs text-slate-400">
          暂无历史会话，发出第一条提问后自动归档。
        </p>
      </div>

      <div class="border-t border-slate-200/80 px-4 py-3 text-[11px] text-slate-500">
        <div class="flex items-center justify-between">
          <span>当前对话轮次</span>
          <span class="font-mono font-semibold text-slate-800 tabular-nums">{{ Math.ceil(messages.length / 2) }} 轮</span>
        </div>
      </div>
    </aside>

    <!-- 中间旗舰对话流 -->
    <section class="flex min-w-0 flex-1 flex-col">
      <!-- 顶部工具条 -->
      <header class="flex h-13 shrink-0 items-center justify-between border-b border-slate-200/80 px-4 sm:px-6">
        <div class="flex items-center gap-2.5">
          <button
            type="button"
            class="hidden rounded-lg p-1.5 text-slate-500 transition-colors hover:bg-slate-100 hover:text-slate-900 md:inline-flex"
            :title="sidebarOpen ? '收起历史栏' : '展开历史栏'"
            @click="sidebarOpen = !sidebarOpen"
          >
            <PanelLeftClose v-if="sidebarOpen" :size="16" />
            <PanelLeftOpen v-else :size="16" />
          </button>
          <span class="flex h-7 w-7 items-center justify-center rounded-lg bg-slate-900 text-white">
            <Sparkles :size="14" />
          </span>
          <div>
            <h1 class="text-sm font-bold text-slate-900">LotFlow AI 顾问</h1>
            <p class="hidden text-[11px] text-slate-400 sm:block">
              规则解答 · 定价参考 · 账户查询 · 改价确认
            </p>
          </div>
        </div>
        <div class="flex items-center gap-2">
          <StatusPill text="在线服务中" tone="success" dot />
          <button
            type="button"
            class="inline-flex items-center gap-1 rounded-lg border border-slate-200 px-2.5 py-1 text-xs font-medium text-slate-700 hover:border-slate-400 md:hidden"
            @click="startNewChat"
          >
            <MessageSquarePlus :size="13" /> 新对话
          </button>
        </div>
      </header>

      <!-- 消息流滚动区 -->
      <div ref="streamContainer" class="flex-1 overflow-y-auto px-4 py-6 sm:px-8">
        <div class="mx-auto max-w-3xl space-y-6">
          <!-- 欢迎空状态 -->
          <div v-if="!messages.length && !loadingMessages" class="py-10 text-center">
            <span class="mx-auto flex h-12 w-12 items-center justify-center rounded-2xl bg-slate-900 text-white">
              <Bot :size="24" />
            </span>
            <h2 class="mt-4 text-xl font-bold tracking-tight text-slate-900">有什么可以帮你的？</h2>
            <p class="mx-auto mt-1.5 max-w-lg text-xs leading-relaxed text-slate-500">
              我可以帮你查平台规则、估算售价、查询账户余额与在售商品，或协助整理需你确认的改价与下架方案。
            </p>
            <div class="mt-8 grid gap-3 text-left sm:grid-cols-2">
              <button
                v-for="item in starterPrompts"
                :key="item.title"
                type="button"
                class="rounded-xl border border-slate-200 bg-white p-4 transition-colors hover:border-slate-900"
                @click="sendQuestion(item.prompt)"
              >
                <span class="inline-block rounded bg-slate-100 px-2 py-0.5 font-mono text-[10px] font-semibold text-slate-600">
                  {{ item.tag }}
                </span>
                <p class="mt-2 text-xs font-semibold text-slate-900">{{ item.title }}</p>
                <p class="mt-1 line-clamp-2 text-[11px] text-slate-500">{{ item.prompt }}</p>
              </button>
            </div>
          </div>

          <div v-if="loadingMessages" class="space-y-4">
            <div v-for="n in 3" :key="n" class="h-20 animate-pulse rounded-xl bg-slate-100" />
          </div>

          <!-- 对话气泡列表 -->
          <article
            v-for="msg in messages"
            :key="msg.id"
            class="flex gap-3"
            :class="msg.role === 'USER' ? 'justify-end' : 'justify-start'"
          >
            <span
              v-if="msg.role === 'ASSISTANT'"
              class="mt-1 flex h-7 w-7 shrink-0 items-center justify-center rounded-lg bg-slate-900 text-white"
            >
              <Bot :size="14" />
            </span>

            <div class="min-w-0 max-w-[88%] space-y-2.5" :class="msg.role === 'USER' ? 'items-end' : ''">
              <!-- User Bubble -->
              <div
                v-if="msg.role === 'USER'"
                class="rounded-2xl rounded-tr-sm bg-slate-900 px-4 py-2.5 text-sm leading-relaxed text-white"
              >
                {{ msg.content }}
              </div>

              <!-- Assistant Block -->
              <template v-else>
                <!-- Agent 推理轨迹折叠胶囊 -->
                <div
                  v-if="msg.intent || msg.steps.length || msg.cacheHit"
                  class="rounded-xl border border-slate-200/80 bg-slate-50/80 text-xs"
                >
                  <button
                    type="button"
                    class="flex w-full items-center justify-between px-3.5 py-2 text-left"
                    @click="msg.stepsExpanded = !msg.stepsExpanded"
                  >
                    <span class="flex flex-wrap items-center gap-2">
                      <Cpu :size="13" class="text-slate-500" />
                      <span class="font-semibold text-slate-700">
                        {{ msg.intent ? (intentLabels[msg.intent] || msg.intent) : '思考与路由中…' }}
                      </span>
                      <span
                        v-if="msg.cacheHit"
                        class="inline-flex items-center gap-1 rounded-full bg-emerald-50 px-2 py-0.5 text-[10px] font-semibold text-emerald-700 ring-1 ring-emerald-200"
                      >
                        <Zap :size="10" /> 快速响应
                      </span>
                      <span v-else-if="msg.steps.length" class="font-mono text-[11px] text-slate-400">
                        {{ msg.steps.length }} 步处理过程
                      </span>
                    </span>
                    <ChevronDown v-if="msg.stepsExpanded" :size="14" class="text-slate-400" />
                    <ChevronRight v-else :size="14" class="text-slate-400" />
                  </button>
                  <div v-if="msg.stepsExpanded && msg.steps.length" class="space-y-1.5 border-t border-slate-200/70 px-3.5 py-2.5">
                    <div v-for="(step, idx) in msg.steps" :key="`${step.node}-${idx}`" class="flex items-start gap-2 text-[11px]">
                      <span class="mt-0.5 font-mono text-slate-400">{{ idx + 1 }}.</span>
                      <div>
                        <span class="font-medium text-slate-700">{{ step.label }}</span>
                        <span v-if="step.detail" class="ml-1.5 text-slate-500">· {{ step.detail }}</span>
                      </div>
                    </div>
                  </div>
                </div>

                <!-- Markdown 正文（含可点击 [K1] 引用胶囊） -->
                <div
                  class="rounded-2xl rounded-tl-sm border border-slate-200/80 bg-white px-4 py-3.5 shadow-2xs"
                  @click="handleMarkdownClick($event, msg)"
                >
                  <div
                    v-if="msg.content"
                    class="copilot-prose"
                    v-html="renderCopilotMarkdown(msg.content)"
                  />
                  <div v-else-if="msg.streaming" class="flex items-center gap-2 text-xs text-slate-400">
                    <span class="h-2 w-2 animate-pulse rounded-full bg-slate-900" />
                    正在思考并组织回复…
                  </div>
                </div>

                <!-- 内嵌 HITL 写操作审批卡片 -->
                <div
                  v-if="msg.pending"
                  class="rounded-xl border border-amber-300/90 bg-amber-50/70 p-4"
                >
                  <div class="flex items-start justify-between gap-3">
                    <div class="flex items-center gap-2">
                      <ShieldAlert :size="17" class="text-amber-700" />
                      <div>
                        <p class="text-xs font-bold text-slate-900">
                          请确认以下操作（{{ msg.pending.actionType === 'TAKEDOWN' ? '下架商品' : '调整价格' }}）
                        </p>
                        <p class="text-[11px] text-slate-600">
                          该操作涉及你的商品变更，需你核对并点击确认后才会实际生效。
                        </p>
                      </div>
                    </div>
                    <StatusPill
                      :text="
                        msg.pending.status === 'EXECUTED'
                          ? '已执行'
                          : msg.pending.status === 'REJECTED'
                            ? '已取消'
                            : '待你确认'
                      "
                      :tone="
                        msg.pending.status === 'EXECUTED'
                          ? 'success'
                          : msg.pending.status === 'REJECTED'
                            ? 'neutral'
                            : 'warning'
                      "
                    />
                  </div>

                  <dl class="mt-3 grid grid-cols-2 gap-2 rounded-lg bg-white/90 p-3 text-xs sm:grid-cols-3">
                    <div v-if="msg.pending.listingId">
                      <dt class="text-[10px] text-slate-400">目标拍品 ID</dt>
                      <dd class="mt-0.5 font-mono font-semibold text-slate-900">#{{ msg.pending.listingId }}</dd>
                    </div>
                    <div v-if="msg.pending.targetPrice != null || msg.pending.newStartPrice != null">
                      <dt class="text-[10px] text-slate-400">目标价格</dt>
                      <dd class="mt-0.5 font-mono font-bold text-red-600">¥{{ msg.pending.targetPrice ?? msg.pending.newStartPrice }}</dd>
                    </div>
                    <div v-if="msg.pending.newSeckillPrice != null">
                      <dt class="text-[10px] text-slate-400">新秒杀价</dt>
                      <dd class="mt-0.5 font-mono font-semibold text-slate-900">¥{{ msg.pending.newSeckillPrice }}</dd>
                    </div>
                    <div v-if="msg.pending.newShopPrice != null">
                      <dt class="text-[10px] text-slate-400">新商城价</dt>
                      <dd class="mt-0.5 font-mono font-semibold text-slate-900">¥{{ msg.pending.newShopPrice }}</dd>
                    </div>
                    <div v-if="msg.pending.reason" class="col-span-2 sm:col-span-3">
                      <dt class="text-[10px] text-slate-400">操作说明</dt>
                      <dd class="mt-0.5 text-slate-700">{{ msg.pending.reason }}</dd>
                    </div>
                  </dl>

                  <p v-if="msg.pending.resultSummary" class="mt-2.5 text-xs font-medium text-emerald-800">
                    {{ msg.pending.resultSummary }}
                  </p>

                  <div v-if="msg.pending.status === 'PENDING'" class="mt-3 flex items-center gap-2">
                    <button
                      type="button"
                      :disabled="approvingId === msg.id"
                      class="inline-flex items-center gap-1.5 rounded-lg bg-slate-900 px-4 py-2 text-xs font-semibold text-white transition-colors hover:bg-emerald-700 disabled:opacity-50"
                      @click="resolveApproval(msg, true)"
                    >
                      <CheckCircle2 :size="14" /> {{ approvingId === msg.id ? '执行中…' : '确认并执行' }}
                    </button>
                    <button
                      type="button"
                      :disabled="approvingId === msg.id"
                      class="inline-flex items-center gap-1.5 rounded-lg border border-slate-300 bg-white px-4 py-2 text-xs font-semibold text-slate-700 transition-colors hover:border-slate-900 disabled:opacity-50"
                      @click="resolveApproval(msg, false)"
                    >
                      <XCircle :size="14" /> 取消操作
                    </button>
                  </div>
                </div>

                <!-- 底部引用条 -->
                <div class="flex flex-wrap items-center justify-between gap-2 px-1 text-[11px] text-slate-400">
                  <div class="flex flex-wrap items-center gap-1.5">
                    <button
                      v-if="msg.citations.length"
                      type="button"
                      class="inline-flex items-center gap-1 rounded-md border border-slate-200 bg-slate-50 px-2 py-0.5 font-medium text-slate-700 transition-colors hover:border-slate-900 hover:bg-white"
                      @click="openCitationDrawer(msg.citations)"
                    >
                      <BookOpen :size="11" /> 查看 {{ msg.citations.length }} 条规则依据
                    </button>
                    <span v-if="msg.latencyMs" class="inline-flex items-center gap-0.5 font-mono tabular-nums">
                      <Clock :size="10" /> {{ (msg.latencyMs / 1000).toFixed(1) }}s
                    </span>
                  </div>
                </div>
              </template>
            </div>
          </article>
        </div>
      </div>

      <!-- 底部输入框 -->
      <div class="shrink-0 border-t border-slate-200/80 bg-white px-4 py-3 sm:px-8">
        <div class="mx-auto max-w-3xl">
          <div class="flex items-end gap-2 rounded-2xl border border-slate-300 bg-slate-50/60 p-2 focus-within:border-slate-900 focus-within:bg-white">
            <textarea
              v-model="input"
              rows="2"
              maxlength="2000"
              placeholder="问问规则、估个价、查查余额，或让顾问协助调整价格…（Enter 发送，Shift+Enter 换行）"
              class="max-h-36 flex-1 resize-none bg-transparent px-2.5 py-1.5 text-sm text-slate-900 outline-none placeholder:text-slate-400"
              @keydown.enter.exact.prevent="sendQuestion()"
            />
            <button
              v-if="streaming"
              type="button"
              class="inline-flex h-9 shrink-0 items-center gap-1.5 rounded-xl bg-red-600 px-3.5 text-xs font-semibold text-white transition-colors hover:bg-red-700"
              @click="stopStreaming"
            >
              <Square :size="12" /> 停止
            </button>
            <button
              v-else
              type="button"
              :disabled="!input.trim()"
              class="inline-flex h-9 shrink-0 items-center gap-1.5 rounded-xl bg-slate-900 px-4 text-xs font-semibold text-white transition-colors hover:bg-slate-800 disabled:bg-slate-200 disabled:text-slate-400"
              @click="sendQuestion()"
            >
              <Send :size="13" /> 发送
            </button>
          </div>
          <p class="mt-1.5 text-center text-[11px] text-slate-400">
            所有规则解答均可点击溯源原文；资金付款、出价及商品变更均需由你本人确认。
          </p>
        </div>
      </div>
    </section>

    <!-- 右侧规则引用溯源抽屉 -->
    <aside
      v-if="drawerOpen"
      class="flex w-80 shrink-0 flex-col border-l border-slate-200 bg-slate-50/70 xl:w-96"
    >
      <div class="flex items-center justify-between border-b border-slate-200/80 px-4 py-3.5">
        <span class="inline-flex items-center gap-1.5 text-xs font-bold text-slate-900">
          <BookOpen :size="14" /> 规则溯源原文 ({{ drawerCitations.length }})
        </span>
        <button
          type="button"
          class="rounded-lg p-1 text-slate-400 hover:bg-slate-200/70 hover:text-slate-900"
          aria-label="关闭溯源抽屉"
          @click="drawerOpen = false"
        >
          <X :size="15" />
        </button>
      </div>
      <div class="flex-1 space-y-3 overflow-y-auto p-4">
        <div
          v-for="(item, idx) in drawerCitations"
          :key="`${citationBadge(item)}-${idx}`"
          class="rounded-xl border bg-white p-3.5 transition-colors"
          :class="
            activeCitationKey === citationBadge(item)
              ? 'border-slate-900 ring-1 ring-slate-900'
              : 'border-slate-200'
          "
        >
          <div class="flex items-center justify-between gap-2">
            <span class="rounded-full bg-slate-900 px-2 py-0.5 font-mono text-[10px] font-bold text-white">
              {{ citationBadge(item) }}
            </span>
            <span
              v-if="typeof item.rerankScore === 'number'"
              class="font-mono text-[11px] font-semibold text-emerald-700 tabular-nums"
            >
              相关度 {{ Math.round(item.rerankScore * 100) }}%
            </span>
          </div>
          <p class="mt-2 text-xs font-bold text-slate-900">{{ item.title }}</p>
          <p class="mt-0.5 text-[11px] text-slate-400">
            来源：{{ friendlyRuleSource(item.sourcePath) }}
          </p>
          <p v-if="item.excerpt" class="mt-2 whitespace-pre-wrap text-xs leading-relaxed text-slate-600">
            {{ formatCitationExcerpt(item.excerpt) }}
          </p>
        </div>
      </div>
    </aside>
  </div>
</template>
