<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import {
  Bot,
  Gavel,
  LayoutDashboard,
  MessageCircle,
  Package,
  PlusCircle,
  Settings,
  ShoppingBag,
  WalletCards,
} from 'lucide-vue-next'
import { useAuthStore } from '@/stores/auth'

const route = useRoute()
const auth = useAuthStore()
const unreadCount = ref(0)

interface SidebarItem {
  label: string
  to: string
  icon: typeof Bot
  badge?: string
  exact?: boolean
  unread?: boolean
}

const groups: Array<{ title: string; items: SidebarItem[] }> = [
  {
    title: '智能与总览',
    items: [
      { label: 'AI 助手', to: '/assistant', icon: Bot },
      { label: '交易总览', to: '/workspace', icon: LayoutDashboard, exact: true },
    ],
  },
  {
    title: '卖家中心',
    items: [
      { label: '发起拍卖', to: '/workspace/publish', icon: PlusCircle },
      { label: '我的拍品', to: '/workspace/listings', icon: Package },
    ],
  },
  {
    title: '买家与资金',
    items: [
      { label: '我的出价', to: '/workspace/bids', icon: Gavel },
      { label: '全部订单', to: '/orders', icon: ShoppingBag },
      { label: '虚拟钱包', to: '/wallet', icon: WalletCards },
      { label: '交易消息', to: '/messages', icon: MessageCircle, unread: true },
      { label: '账号设置', to: '/settings', icon: Settings },
    ],
  },
]

function isActive(to: string, exact = false): boolean {
  if (exact) return route.path === to
  return route.path === to || route.path.startsWith(`${to}/`)
}

function handleUnreadEvent(event: Event): void {
  const custom = event as CustomEvent<number>
  if (typeof custom.detail === 'number') unreadCount.value = custom.detail
}

onMounted(() => window.addEventListener('lotflow:unread-changed', handleUnreadEvent))
onBeforeUnmount(() => window.removeEventListener('lotflow:unread-changed', handleUnreadEvent))
</script>

<template>
  <aside class="w-full shrink-0 lg:w-56">
    <div class="rounded-xl border border-slate-200/80 bg-white p-3">
      <div class="mb-3 flex items-center gap-2.5 border-b border-slate-100 px-2 pb-3">
        <span class="flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-slate-900 text-xs font-bold text-white">
          {{ auth.displayName.slice(0, 1) }}
        </span>
        <div class="min-w-0">
          <p class="truncate text-sm font-semibold text-slate-900">{{ auth.displayName }}</p>
          <p class="font-mono text-[11px] text-slate-500 tabular-nums">
            信用分 {{ auth.user?.creditScore ?? '—' }}
          </p>
        </div>
      </div>

      <div class="space-y-4">
        <div v-for="group in groups" :key="group.title">
          <p class="mb-1 px-2 text-[11px] font-semibold tracking-wider text-slate-400 uppercase">
            {{ group.title }}
          </p>
          <nav class="space-y-0.5">
            <RouterLink
              v-for="item in group.items"
              :key="item.to"
              :to="item.to"
              class="flex items-center justify-between rounded-lg px-2.5 py-2 text-xs font-medium transition-colors"
              :class="
                isActive(item.to, item.exact)
                  ? 'bg-slate-900 text-white'
                  : 'text-slate-600 hover:bg-slate-100 hover:text-slate-900'
              "
            >
              <span class="flex items-center gap-2">
                <component :is="item.icon" :size="15" />
                {{ item.label }}
              </span>
              <span
                v-if="item.badge"
                class="rounded px-1.5 py-0.5 font-mono text-[10px] font-semibold"
                :class="isActive(item.to, item.exact) ? 'bg-white/20 text-white' : 'bg-emerald-50 text-emerald-700'"
              >
                {{ item.badge }}
              </span>
              <span
                v-else-if="item.unread && unreadCount > 0"
                class="rounded-full bg-red-600 px-1.5 py-0.5 font-mono text-[10px] font-semibold text-white"
              >
                {{ unreadCount }}
              </span>
            </RouterLink>
          </nav>
        </div>
      </div>
    </div>
  </aside>
</template>
