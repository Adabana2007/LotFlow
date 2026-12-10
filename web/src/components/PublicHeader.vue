<script setup lang="ts">
import { computed, ref } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  Bot,
  ChevronDown,
  Gavel,
  LayoutDashboard,
  LogOut,
  Plus,
  Search,
  ShieldCheck,
  Sparkles,
  UserCheck,
  Users,
} from 'lucide-vue-next'
import BrandMark from '@/components/BrandMark.vue'
import { useAuthStore } from '@/stores/auth'
import { errorMessage } from '@/api/client'
import { DEMO_PERSONAS, switchDemoPersona, type DemoPersona } from '@/utils/demo'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const demoOpen = ref(false)
const switchingKey = ref<string | null>(null)

const navItems = computed(() => {
  const items = [
    { label: '拍场大厅', to: '/auctions', match: ['/auctions', '/seckill', '/shop', '/listings'], icon: Gavel },
    { label: 'AI 助手', to: '/assistant', match: ['/assistant'], icon: Sparkles },
    { label: '我的交易', to: '/workspace', match: ['/workspace', '/orders', '/wallet', '/messages', '/settings'], icon: LayoutDashboard },
  ]
  if (auth.isAdmin) {
    items.push({ label: '运营后台', to: '/admin', match: ['/admin'], icon: ShieldCheck })
  }
  return items
})

function isActive(prefixes: string[]): boolean {
  return prefixes.some((prefix) => route.path === prefix || route.path.startsWith(`${prefix}/`))
}

async function handleSwitchPersona(persona: DemoPersona): Promise<void> {
  if (switchingKey.value) return
  switchingKey.value = persona.key
  try {
    await switchDemoPersona(auth, persona)
    demoOpen.value = false
    ElMessage.success(`已切换为「${persona.label}」(${auth.displayName})`)
    await router.push(persona.landing)
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    switchingKey.value = null
  }
}

async function handleLogout(): Promise<void> {
  await auth.logout()
  ElMessage.success('已退出登录')
  await router.push('/')
}
</script>

<template>
  <header class="sticky top-0 z-30 h-[60px] border-b border-slate-200/80 bg-white/90 backdrop-blur-md">
    <div class="mx-auto flex h-full max-w-7xl items-center justify-between gap-4 px-4 sm:px-6">
      <div class="flex items-center gap-7">
        <BrandMark />
        <nav class="hidden items-center gap-1 md:flex" aria-label="主导航">
          <RouterLink
            v-for="item in navItems"
            :key="item.to"
            :to="item.to"
            class="inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 text-sm font-medium transition-colors"
            :class="
              isActive(item.match)
                ? 'bg-slate-900 text-white'
                : 'text-slate-600 hover:bg-slate-100 hover:text-slate-900'
            "
          >
            <component :is="item.icon" :size="14" />
            {{ item.label }}
          </RouterLink>
        </nav>
      </div>

      <div class="flex items-center gap-2">
        <RouterLink
          to="/search"
          class="inline-flex h-9 items-center gap-1.5 rounded-lg border border-slate-200 bg-slate-50 px-3 text-xs font-medium text-slate-600 transition-colors hover:border-slate-300 hover:bg-white hover:text-slate-900"
          title="AI 语义找物"
        >
          <Search :size="14" />
          <span class="hidden sm:inline">AI 找物</span>
        </RouterLink>

        <!-- 演示角色一键切换 -->
        <div class="relative">
          <button
            type="button"
            class="inline-flex h-9 items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-2.5 text-xs font-medium text-slate-700 transition-colors hover:border-slate-400"
            @click="demoOpen = !demoOpen"
          >
            <Users :size="14" class="text-slate-500" />
            <span class="hidden lg:inline">演示角色</span>
            <ChevronDown :size="13" class="text-slate-400" />
          </button>

          <div
            v-if="demoOpen"
            class="fixed inset-0 z-40"
            @click="demoOpen = false"
          />
          <div
            v-if="demoOpen"
            class="absolute right-0 z-50 mt-2 w-64 rounded-xl border border-slate-200 bg-white p-2 shadow-lg"
          >
            <div class="px-2.5 py-1.5">
              <p class="text-[11px] font-semibold tracking-wider text-slate-400 uppercase">快速切换演示角色</p>
              <p class="mt-0.5 text-[11px] text-slate-500">自动登录或初始化本地演示账号</p>
            </div>
            <div class="mt-1 space-y-1">
              <button
                v-for="persona in DEMO_PERSONAS"
                :key="persona.key"
                type="button"
                :disabled="Boolean(switchingKey)"
                class="flex w-full items-start gap-2.5 rounded-lg px-2.5 py-2 text-left transition-colors hover:bg-slate-50 disabled:opacity-50"
                @click="handleSwitchPersona(persona)"
              >
                <span class="mt-0.5 flex h-7 w-7 shrink-0 items-center justify-center rounded-md bg-slate-100 text-slate-700">
                  <ShieldCheck v-if="persona.key === 'admin'" :size="14" />
                  <Bot v-else-if="persona.key === 'seller'" :size="14" />
                  <UserCheck v-else :size="14" />
                </span>
                <span class="min-w-0 flex-1">
                  <span class="flex items-center justify-between text-xs font-semibold text-slate-900">
                    {{ persona.label }}
                    <span v-if="switchingKey === persona.key" class="font-mono text-[10px] text-slate-400">切换中…</span>
                  </span>
                  <span class="block text-[11px] text-slate-500">{{ persona.subtitle }}</span>
                </span>
              </button>
            </div>
          </div>
        </div>

        <template v-if="auth.isAuthenticated">
          <RouterLink
            to="/workspace/publish"
            class="hidden h-9 items-center gap-1 rounded-lg bg-slate-900 px-3 text-xs font-medium text-white transition-colors hover:bg-slate-800 sm:inline-flex"
          >
            <Plus :size="14" /> 发起拍卖
          </RouterLink>
          <RouterLink
            to="/workspace"
            class="inline-flex h-9 items-center gap-2 rounded-lg border border-slate-200 bg-white px-2.5 text-xs font-medium text-slate-800 transition-colors hover:border-slate-400"
          >
            <span class="flex h-6 w-6 items-center justify-center rounded-full bg-slate-900 text-[11px] font-semibold text-white">
              {{ auth.displayName.slice(0, 1) }}
            </span>
            <span class="hidden max-w-[88px] truncate sm:inline">{{ auth.displayName }}</span>
          </RouterLink>
          <button
            type="button"
            class="inline-flex h-9 w-9 items-center justify-center rounded-lg border border-slate-200 text-slate-500 transition-colors hover:border-slate-300 hover:text-slate-900"
            title="退出登录"
            aria-label="退出登录"
            @click="handleLogout"
          >
            <LogOut :size="15" />
          </button>
        </template>
        <RouterLink
          v-else
          to="/auth"
          class="inline-flex h-9 items-center rounded-lg bg-slate-900 px-3.5 text-xs font-semibold text-white transition-colors hover:bg-slate-800"
        >
          登录 / 注册
        </RouterLink>
      </div>
    </div>
  </header>
</template>
