<script setup lang="ts">
import { RouterLink, RouterView, useRoute, useRouter } from 'vue-router'
import {
  Activity,
  ArrowLeft,
  BookOpenCheck,
  Bot,
  ClipboardCheck,
  LayoutGrid,
  LogOut,
  MessageSquareWarning,
  PackageSearch,
  ShieldAlert,
  Users,
  WalletCards,
} from 'lucide-vue-next'
import BrandMark from '@/components/BrandMark.vue'
import { useAuthStore } from '@/stores/auth'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

interface AdminNavItem {
  label: string
  to: string
  icon: typeof LayoutGrid
  exact?: boolean
}

const sections: Array<{ title: string; items: AdminNavItem[] }> = [
  {
    title: '运营监控',
    items: [
      { label: '运营总览', to: '/admin', icon: LayoutGrid, exact: true },
      { label: '商品审核', to: '/admin/reviews', icon: ClipboardCheck },
      { label: '聊天风险', to: '/admin/risk', icon: MessageSquareWarning },
      { label: '交易争议', to: '/admin/disputes', icon: ShieldAlert },
    ],
  },
  {
    title: '交易与资金',
    items: [
      { label: '订单运营', to: '/admin/orders', icon: PackageSearch },
      { label: '库存诊断', to: '/admin/inventory', icon: Activity },
      { label: '资金对账', to: '/admin/finance', icon: WalletCards },
      { label: '用户信用', to: '/admin/users', icon: Users },
    ],
  },
  {
    title: 'AI 与知识库治理',
    items: [
      { label: 'AI 审计与成本', to: '/admin/ai-logs', icon: Bot },
      { label: '知识库与检索调试', to: '/admin/knowledge', icon: BookOpenCheck },
    ],
  },
]

function isActive(to: string, exact = false): boolean {
  if (exact) return route.path === to
  return route.path === to || route.path.startsWith(`${to}/`)
}

async function handleLogout(): Promise<void> {
  await auth.logout()
  await router.push('/auth')
}
</script>

<template>
  <div class="flex min-h-screen bg-slate-50 text-slate-900">
    <aside class="hidden w-60 shrink-0 flex-col border-r border-slate-800 bg-slate-950 text-slate-300 lg:flex">
      <div class="flex h-[60px] items-center justify-between border-b border-slate-800/80 px-5">
        <BrandMark light />
        <span class="rounded bg-slate-800 px-1.5 py-0.5 font-mono text-[10px] font-semibold text-slate-300">
          ADMIN
        </span>
      </div>

      <nav class="flex-1 space-y-6 overflow-y-auto px-3 py-5">
        <div v-for="section in sections" :key="section.title">
          <p class="mb-1.5 px-2.5 font-mono text-[10px] font-semibold tracking-wider text-slate-500 uppercase">
            {{ section.title }}
          </p>
          <div class="space-y-0.5">
            <RouterLink
              v-for="item in section.items"
              :key="item.to"
              :to="item.to"
              class="flex items-center gap-2.5 rounded-lg px-2.5 py-2 text-xs font-medium transition-colors"
              :class="
                isActive(item.to, item.exact)
                  ? 'bg-white text-slate-950'
                  : 'text-slate-400 hover:bg-slate-900 hover:text-white'
              "
            >
              <component :is="item.icon" :size="15" />
              {{ item.label }}
            </RouterLink>
          </div>
        </div>
      </nav>

      <div class="border-t border-slate-800/80 p-3 space-y-1">
        <RouterLink
          to="/"
          class="flex items-center gap-2 rounded-lg px-2.5 py-2 text-xs font-medium text-slate-400 transition-colors hover:bg-slate-900 hover:text-white"
        >
          <ArrowLeft :size="14" /> 返回前台拍场
        </RouterLink>
        <button
          type="button"
          class="flex w-full items-center gap-2 rounded-lg px-2.5 py-2 text-xs font-medium text-slate-400 transition-colors hover:bg-slate-900 hover:text-red-400"
          @click="handleLogout"
        >
          <LogOut :size="14" /> 退出管理员登录
        </button>
      </div>
    </aside>

    <div class="flex min-w-0 flex-1 flex-col">
      <header class="sticky top-0 z-20 flex h-[60px] items-center justify-between border-b border-slate-200/80 bg-white/90 px-4 backdrop-blur-md sm:px-8">
        <div class="flex items-center gap-3">
          <div class="lg:hidden">
            <BrandMark compact />
          </div>
          <span class="text-sm font-semibold text-slate-900">{{ route.meta.title || '运营后台' }}</span>
        </div>
        <div class="flex items-center gap-3 text-xs text-slate-600">
          <RouterLink to="/assistant" class="rounded-lg border border-slate-200 px-2.5 py-1.5 font-medium hover:border-slate-400 hover:text-slate-900">
            AI 助手
          </RouterLink>
          <span class="hidden rounded-full bg-slate-100 px-2.5 py-1 font-medium text-slate-700 sm:inline">
            {{ auth.displayName }}
          </span>
        </div>
      </header>
      <main class="mx-auto w-full max-w-6xl flex-1 px-4 py-7 sm:px-8">
        <RouterView />
      </main>
    </div>
  </div>
</template>
