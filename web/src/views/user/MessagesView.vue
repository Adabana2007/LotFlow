<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { MessageCircle, Search, Send, ShieldAlert, Wifi, WifiOff } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import StatusPill from '@/components/StatusPill.vue'
import { apiRequest, errorMessage } from '@/api/client'
import { useRealtime } from '@/composables/useRealtime'
import { useAuthStore } from '@/stores/auth'
import type { ConversationSummaryVO, CursorPage, MessageVO } from '@/types/api'
import { formatDateTime } from '@/utils/format'

const route = useRoute()
const auth = useAuthStore()
const loading = ref(true)
const messageLoading = ref(false)
const sending = ref(false)
const loadError = ref('')
const messageError = ref('')
const conversations = ref<ConversationSummaryVO[]>([])
const messages = ref<MessageVO[]>([])
const selectedId = ref('')
const search = ref('')
const draft = ref('')
const stream = ref<HTMLElement | null>(null)
const subscribedIds = new Set<string>()

const realtime = useRealtime({
  onConnect: () => {
    subscribeAll()
    if (selectedId.value) void loadMessages(selectedId.value, true)
  },
  onError: (msg) => {
    messageError.value = msg
  },
})

const selected = computed(() => conversations.value.find((item) => item.id === selectedId.value) || null)
const visibleConversations = computed(() => {
  const keyword = search.value.trim().toLowerCase()
  if (!keyword) return conversations.value
  return conversations.value.filter((item) =>
    `${item.listingTitle}${item.otherPartyName}${item.lastMessage}`.toLowerCase().includes(keyword),
  )
})
const totalUnread = computed(() => conversations.value.reduce((sum, item) => sum + item.unreadCount, 0))

function notifyUnread(): void {
  window.dispatchEvent(new CustomEvent('lotflow:unread-changed', { detail: totalUnread.value }))
}

function sortMessages(): void {
  messages.value = [...new Map(messages.value.map((m) => [m.id, m])).values()].sort((a, b) => a.sequence - b.sequence)
}

async function scrollToBottom(): Promise<void> {
  await nextTick()
  if (stream.value) stream.value.scrollTop = stream.value.scrollHeight
}

function updateConversation(message: MessageVO): ConversationSummaryVO | undefined {
  const summary = conversations.value.find((item) => item.id === message.conversationId)
  if (!summary) return undefined
  summary.lastSequence = Math.max(summary.lastSequence, message.sequence)
  summary.lastMessage = message.content
  summary.lastMessageAt = message.occurredAt
  return summary
}

function appendMessage(message: MessageVO): boolean {
  if (messages.value.some((item) => item.id === message.id || item.sequence === message.sequence)) return false
  messages.value.push(message)
  sortMessages()
  return true
}

async function markRead(sequence: number): Promise<void> {
  if (!selected.value || sequence <= 0) return
  try {
    await apiRequest<{ unread: number }>(`/conversations/${selected.value.id}/read-cursor?sequence=${sequence}`, {
      method: 'PUT',
    })
    const summary = conversations.value.find((item) => item.id === selected.value?.id)
    if (summary) summary.unreadCount = 0
    notifyUnread()
  } catch (error) {
    messageError.value = errorMessage(error)
  }
}

async function loadMessages(id: string, resume = false): Promise<void> {
  if (!id || messageLoading.value) return
  messageLoading.value = true
  messageError.value = ''
  try {
    const lastSequence = resume ? messages.value.at(-1)?.sequence || 0 : 0
    const suffix = lastSequence > 0 ? `&afterSequence=${lastSequence}` : ''
    const page = await apiRequest<CursorPage<MessageVO>>(`/conversations/${id}/messages?limit=100${suffix}`)
    if (!resume) messages.value = []
    for (const message of page.items) appendMessage(message)
    await scrollToBottom()
    const latest = messages.value.at(-1)
    if (latest) await markRead(latest.sequence)
  } catch (error) {
    messageError.value = errorMessage(error)
  } finally {
    messageLoading.value = false
  }
}

async function selectConversation(id: string): Promise<void> {
  if (!id) return
  if (selectedId.value === id) {
    const summary = conversations.value.find((item) => item.id === id)
    if (summary) await markRead(summary.lastSequence)
    return
  }
  selectedId.value = id
  messages.value = []
  await loadMessages(id)
}

function subscribeAll(): void {
  for (const conv of conversations.value) {
    if (subscribedIds.has(conv.id)) continue
    subscribedIds.add(conv.id)
    realtime.subscribe<MessageVO>(`/topic/conversations/${conv.id}`, (envelope) => {
      if (envelope.type !== 'MESSAGE_CREATED' || !envelope.data) return
      const msg = envelope.data
      const summary = updateConversation(msg)
      if (msg.conversationId === selectedId.value) {
        if (appendMessage(msg)) void scrollToBottom()
        void markRead(msg.sequence)
      } else if (summary) {
        summary.unreadCount += 1
        notifyUnread()
      }
    })
  }
}

async function loadConversations(): Promise<void> {
  loading.value = true
  loadError.value = ''
  try {
    const page = await apiRequest<CursorPage<ConversationSummaryVO>>('/conversations?limit=100')
    conversations.value = page.items
    subscribeAll()
    const queryId = String(route.query.conversationId || '')
    const target = page.items.find((item) => item.id === queryId) || page.items[0]
    if (target) await selectConversation(target.id)
    notifyUnread()
  } catch (error) {
    conversations.value = []
    messages.value = []
    loadError.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

async function send(): Promise<void> {
  const content = draft.value.trim()
  if (!selected.value || !content || sending.value) return
  sending.value = true
  messageError.value = ''
  try {
    const message = await apiRequest<MessageVO>(`/conversations/${selected.value.id}/messages`, {
      method: 'POST',
      body: JSON.stringify({ content }),
    })
    if (appendMessage(message)) {
      updateConversation(message)
      draft.value = ''
      await scrollToBottom()
    }
  } catch (error) {
    messageError.value = errorMessage(error)
  } finally {
    sending.value = false
  }
}

onMounted(async () => {
  await loadConversations()
  realtime.connect()
})
</script>

<template>
  <div class="space-y-5">
    <PageHeading
      eyebrow="MESSAGES"
      title="交易消息"
      description="消息会安全保存并实时送达，网络恢复后自动补齐记录；涉及站外转账将自动进行安全提醒。"
    >
      <template #actions>
        <StatusPill
          :text="realtime.connected.value ? '实时在线' : '连接同步中'"
          :tone="realtime.connected.value ? 'success' : 'warning'"
          dot
        />
      </template>
    </PageHeading>

    <div class="grid h-[620px] overflow-hidden rounded-2xl border border-slate-200/80 bg-white lg:grid-cols-12">
      <!-- 会话列表 -->
      <section class="flex flex-col border-r border-slate-200 lg:col-span-4">
        <div class="border-b border-slate-100 p-3">
          <label class="relative block">
            <Search :size="14" class="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-slate-400" />
            <input
              v-model="search"
              placeholder="搜索对方或拍品"
              class="h-9 w-full rounded-lg border border-slate-200 bg-slate-50 pr-3 pl-8 text-xs outline-none focus:border-slate-900 focus:bg-white"
            />
          </label>
          <div class="mt-2 flex items-center justify-between px-1 text-[11px] text-slate-500">
            <span class="inline-flex items-center gap-1">
              <Wifi v-if="realtime.connected.value" :size="12" class="text-emerald-600" />
              <WifiOff v-else :size="12" class="text-amber-600" />
              {{ realtime.connected.value ? '实时在线' : '重连中' }}
            </span>
            <strong class="font-mono text-slate-800">{{ totalUnread }} 条未读</strong>
          </div>
        </div>

        <div class="flex-1 divide-y divide-slate-100 overflow-y-auto">
          <button
            v-for="conv in visibleConversations"
            :key="conv.id"
            type="button"
            class="flex w-full items-start gap-3 px-4 py-3 text-left transition-colors"
            :class="selectedId === conv.id ? 'bg-slate-900 text-white' : 'hover:bg-slate-50'"
            @click="selectConversation(conv.id)"
          >
            <span
              class="flex h-8 w-8 shrink-0 items-center justify-center rounded-full text-xs font-bold"
              :class="selectedId === conv.id ? 'bg-white text-slate-900' : 'bg-slate-200 text-slate-700'"
            >
              {{ conv.otherPartyName.slice(0, 1) }}
            </span>
            <div class="min-w-0 flex-1">
              <div class="flex items-center justify-between gap-2">
                <span class="truncate text-xs font-semibold">{{ conv.otherPartyName }}</span>
                <span class="shrink-0 font-mono text-[10px]" :class="selectedId === conv.id ? 'text-slate-300' : 'text-slate-400'">
                  {{ conv.unreadCount ? `${conv.unreadCount} 未读` : formatDateTime(conv.lastMessageAt) }}
                </span>
              </div>
              <p class="truncate text-[11px]" :class="selectedId === conv.id ? 'text-slate-300' : 'text-slate-500'">
                {{ conv.listingTitle }}
              </p>
              <p class="mt-0.5 truncate text-[11px]" :class="selectedId === conv.id ? 'text-slate-400' : 'text-slate-400'">
                {{ conv.lastMessage || '暂无消息' }}
              </p>
            </div>
          </button>
          <div v-if="!visibleConversations.length && !loading" class="p-8 text-center text-xs text-slate-400">
            <MessageCircle :size="20" class="mx-auto mb-2 text-slate-300" />
            {{ loadError || '暂无会话，可从拍品详情页联系卖家。' }}
          </div>
        </div>
      </section>

      <!-- 聊天主窗口 -->
      <section v-if="selected" class="flex flex-col lg:col-span-8">
        <header class="flex items-center justify-between border-b border-slate-100 px-5 py-3.5">
          <div class="min-w-0">
            <p class="truncate text-sm font-bold text-slate-900">{{ selected.otherPartyName }}</p>
            <p class="truncate text-xs text-slate-500">{{ selected.listingTitle }}</p>
          </div>
          <StatusPill
            :text="selected.status === 'OPEN' ? '会话进行中' : '已关闭'"
            :tone="selected.status === 'OPEN' ? 'success' : 'neutral'"
          />
        </header>

        <div ref="stream" class="flex-1 space-y-3 overflow-y-auto bg-slate-50/50 p-5">
          <div
            v-for="msg in messages"
            :key="msg.id"
            class="flex"
            :class="msg.senderId === auth.user?.id ? 'justify-end' : 'justify-start'"
          >
            <div
              class="max-w-[75%] rounded-2xl px-4 py-2.5 text-xs leading-relaxed"
              :class="
                msg.senderId === auth.user?.id
                  ? 'rounded-tr-sm bg-slate-900 text-white'
                  : 'rounded-tl-sm border border-slate-200 bg-white text-slate-800'
              "
            >
              <p class="whitespace-pre-wrap">{{ msg.content }}</p>
              <span
                class="mt-1 block font-mono text-[10px]"
                :class="msg.senderId === auth.user?.id ? 'text-slate-400' : 'text-slate-400'"
              >
                {{ formatDateTime(msg.occurredAt) }} · #{{ msg.sequence }}
              </span>
            </div>
          </div>

          <div v-if="messageError" class="rounded-lg border border-red-200 bg-red-50 px-3 py-2 text-xs text-red-700">
            {{ messageError }}
          </div>

          <div class="flex items-center gap-2 rounded-lg bg-slate-100/80 px-3 py-2 text-[11px] text-slate-500">
            <ShieldAlert :size="14" class="shrink-0 text-amber-600" />
            <span>平台风控仅做风险提示与人工复核，不自动封号；请勿进行站外转账。</span>
          </div>
        </div>

        <div class="border-t border-slate-200/80 bg-white p-3.5">
          <div class="flex items-end gap-2">
            <textarea
              v-model="draft"
              rows="2"
              maxlength="4000"
              placeholder="输入消息（Ctrl + Enter 发送）"
              class="flex-1 resize-none rounded-xl border border-slate-200 bg-slate-50 px-3 py-2 text-xs outline-none focus:border-slate-900 focus:bg-white"
              @keydown.ctrl.enter.prevent="send"
            />
            <button
              type="button"
              :disabled="sending || !draft.trim()"
              class="inline-flex h-9 items-center gap-1.5 rounded-xl bg-slate-900 px-4 text-xs font-semibold text-white hover:bg-slate-800 disabled:opacity-40"
              @click="send"
            >
              <Send :size="13" /> {{ sending ? '发送中…' : '发送' }}
            </button>
          </div>
        </div>
      </section>

      <div v-else class="flex flex-col items-center justify-center p-10 text-center text-xs text-slate-400 lg:col-span-8">
        <MessageCircle :size="28" class="mb-2 text-slate-300" />
        <p class="font-semibold text-slate-700">选择一个会话开始沟通</p>
        <p class="mt-1">所有交易沟通记录均会安全存档，用于履约及争议核验。</p>
      </div>
    </div>
  </div>
</template>
