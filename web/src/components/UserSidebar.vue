<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import {
  Gavel,
  Home,
  MessageCircle,
  Package,
  PlusCircle,
  Settings,
  ShoppingBag,
  Sparkles,
  WalletCards,
} from 'lucide-vue-next'
import { useAuthStore } from '@/stores/auth'
import { creditLevelText } from '@/utils/format'

const route = useRoute()
const auth = useAuthStore()
const unreadCount = ref(0)

interface SidebarItem {
  label: string
  to: string
  icon: typeof Home
  exact?: boolean
  unread?: boolean
}

const groups: Array<{ title: string; items: SidebarItem[] }> = [
  {
    title: '个人中心',
    items: [
      { label: '我的主页', to: '/workspace', icon: Home, exact: true },
      { label: 'AI 顾问', to: '/assistant', icon: Sparkles },
    ],
  },
  {
    title: '我是卖家',
    items: [
      { label: '我要出售', to: '/workspace/publish', icon: PlusCircle },
      { label: '我发布的', to: '/workspace/listings', icon: Package },
    ],
  },
  {
    title: '我是买家与资金',
    items: [
      { label: '我的参拍', to: '/workspace/bids', icon: Gavel },
      { label: '我的订单', to: '/orders', icon: ShoppingBag },
      { label: '我的余额', to: '/wallet', icon: WalletCards },
      { label: '私信消息', to: '/messages', icon: MessageCircle, unread: true },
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
    <div class="rounded-2xl border border-slate-200/80 bg-white p-3.5">
      <div class="mb-3.5 flex items-center gap-3 border-b border-slate-100 px-1.5 pb-3.5">
        <span class="flex h-10 w-10 shrink-0 items-center justify-center rounded-full bg-slate-900 text-sm font-bold text-white">
          {{ auth.displayName.slice(0, 1) }}
        </span>
        <div class="min-w-0">
          <p class="truncate text-sm font-bold text-slate-900">{{ auth.displayName }}</p>
          <p class="mt-0.5 text-[11px] font-medium text-emerald-700">
            {{ creditLevelText(auth.user?.creditScore) }} · {{ auth.user?.creditScore ?? 100 }} 分
          </p>
        </div>
      </div>

      <div class="space-y-4">
        <div v-for="group in groups" :key="group.title">
          <p class="mb-1.5 px-2 text-[11px] font-semibold text-slate-400">
            {{ group.title }}
          </p>
          <nav class="space-y-0.5">
            <RouterLink
              v-for="item in group.items"
              :key="item.to"
              :to="item.to"
              class="flex items-center justify-between rounded-xl px-3 py-2 text-xs font-semibold transition-colors"
              :class="
                isActive(item.to, item.exact)
                  ? 'bg-slate-900 text-white'
                  : 'text-slate-600 hover:bg-slate-100 hover:text-slate-950'
              "
            >
              <span class="flex items-center gap-2.5">
                <component :is="item.icon" :size="15" />
                {{ item.label }}
              </span>
              <span
                v-if="item.unread && unreadCount > 0"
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
