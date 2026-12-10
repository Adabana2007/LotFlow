<script setup lang="ts">
import { ref } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  ChevronDown,
  LayoutGrid,
  LogOut,
  Plus,
  Search,
  ShieldCheck,
  Sparkles,
  UserRound,
} from 'lucide-vue-next'
import BrandMark from '@/components/BrandMark.vue'
import { useAuthStore } from '@/stores/auth'
import { CORE_CATEGORIES } from '@/utils/format'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const searchQuery = ref('')
const categoryOpen = ref(false)
const accountOpen = ref(false)

const channels = [
  { label: '拍卖', to: '/auctions', match: ['/auctions'] },
  { label: '秒杀', to: '/seckill', match: ['/seckill'] },
  { label: '商城', to: '/shop', match: ['/shop'] },
]

function isActive(prefixes: string[]): boolean {
  return prefixes.some((prefix) => route.path === prefix || route.path.startsWith(`${prefix}/`))
}

function submitSearch(): void {
  const q = searchQuery.value.trim()
  if (q) {
    void router.push({ path: '/search', query: { q } })
  } else {
    void router.push('/search')
  }
}

function goCategory(code: string): void {
  categoryOpen.value = false
  void router.push({ path: '/auctions', query: { category: code } })
}

async function handleLogout(): Promise<void> {
  accountOpen.value = false
  await auth.logout()
  ElMessage.success('已退出登录')
  await router.push('/')
}
</script>

<template>
  <header class="sticky top-0 z-30 h-16 border-b border-slate-200/80 bg-white/95 backdrop-blur-md">
    <div class="mx-auto flex h-full max-w-7xl items-center justify-between gap-4 px-4 sm:px-6">
      <!-- 左侧：品牌 + 三大核心频道 + 分类下拉 -->
      <div class="flex shrink-0 items-center gap-6">
        <BrandMark />
        <nav class="hidden items-center gap-1 md:flex" aria-label="主导航">
          <RouterLink
            v-for="item in channels"
            :key="item.to"
            :to="item.to"
            class="rounded-lg px-3 py-1.5 text-sm font-semibold transition-colors"
            :class="
              isActive(item.match)
                ? 'bg-slate-900 text-white'
                : 'text-slate-700 hover:bg-slate-100 hover:text-slate-950'
            "
          >
            {{ item.label }}
          </RouterLink>

          <!-- 8 大核心通用分类下拉面板 -->
          <div class="relative">
            <button
              type="button"
              class="inline-flex items-center gap-1 rounded-lg px-3 py-1.5 text-sm font-semibold transition-colors"
              :class="categoryOpen ? 'bg-slate-100 text-slate-950' : 'text-slate-700 hover:bg-slate-100 hover:text-slate-950'"
              @click="categoryOpen = !categoryOpen"
            >
              <LayoutGrid :size="14" class="text-slate-500" />
              分类
              <ChevronDown :size="13" class="text-slate-400 transition-transform" :class="{ 'rotate-180': categoryOpen }" />
            </button>

            <div v-if="categoryOpen" class="fixed inset-0 z-40" @click="categoryOpen = false" />
            <div
              v-if="categoryOpen"
              class="absolute left-0 z-50 mt-2.5 w-[540px] rounded-2xl border border-slate-200/90 bg-white p-4 shadow-xl"
            >
              <div class="mb-3 flex items-center justify-between px-1">
                <span class="text-xs font-semibold text-slate-900">全部分类</span>
                <RouterLink
                  to="/auctions"
                  class="text-xs font-medium text-slate-500 hover:text-slate-900"
                  @click="categoryOpen = false"
                >
                  查看全部在售 →
                </RouterLink>
              </div>
              <div class="grid grid-cols-2 gap-2 sm:grid-cols-4">
                <button
                  v-for="cat in CORE_CATEGORIES"
                  :key="cat.code"
                  type="button"
                  class="group rounded-xl border border-slate-100 bg-slate-50/70 p-3 text-left transition-all hover:border-slate-300 hover:bg-white hover:shadow-xs"
                  @click="goCategory(cat.code)"
                >
                  <span class="block text-xs font-bold text-slate-900 group-hover:text-red-600">{{ cat.label }}</span>
                  <span class="mt-1 block line-clamp-1 text-[10px] text-slate-400">{{ cat.subtitle }}</span>
                </button>
              </div>
            </div>
          </div>
        </nav>
      </div>

      <!-- 中间：全局简洁搜索框 -->
      <form class="hidden flex-1 max-w-md lg:block" @submit.prevent="submitSearch">
        <label class="relative block">
          <Search :size="15" class="pointer-events-none absolute top-1/2 left-3.5 -translate-y-1/2 text-slate-400" />
          <input
            v-model="searchQuery"
            type="search"
            placeholder="搜手机、相机、潮玩、腕表、乐器…"
            class="h-10 w-full rounded-full border border-slate-200 bg-slate-50 pr-4 pl-10 text-xs text-slate-900 outline-none transition-colors placeholder:text-slate-400 focus:border-slate-900 focus:bg-white"
          />
        </label>
      </form>

      <!-- 右侧：AI 顾问 + 我要出售 + 登录/账号 -->
      <div class="flex shrink-0 items-center gap-2">
        <RouterLink
          to="/search"
          class="inline-flex h-9 w-9 items-center justify-center rounded-full border border-slate-200 text-slate-600 hover:border-slate-400 lg:hidden"
          aria-label="搜索"
        >
          <Search :size="15" />
        </RouterLink>

        <RouterLink
          to="/assistant"
          class="inline-flex h-9 items-center gap-1.5 rounded-full border px-3 text-xs font-semibold transition-colors"
          :class="
            isActive(['/assistant'])
              ? 'border-slate-900 bg-slate-900 text-white'
              : 'border-slate-200 bg-white text-slate-700 hover:border-slate-400 hover:text-slate-950'
          "
        >
          <Sparkles :size="13" :class="isActive(['/assistant']) ? 'text-amber-300' : 'text-red-600'" />
          <span class="hidden sm:inline">AI 顾问</span>
        </RouterLink>

        <RouterLink
          to="/workspace/publish"
          class="inline-flex h-9 items-center gap-1 rounded-full bg-slate-900 px-4 text-xs font-semibold text-white transition-colors hover:bg-slate-800"
        >
          <Plus :size="14" />
          <span>我要出售</span>
        </RouterLink>

        <div v-if="auth.isAuthenticated" class="relative">
          <button
            type="button"
            class="inline-flex h-9 items-center gap-2 rounded-full border border-slate-200 bg-white py-1 pr-2.5 pl-1.5 text-xs font-semibold text-slate-800 transition-colors hover:border-slate-400"
            @click="accountOpen = !accountOpen"
          >
            <span class="flex h-6 w-6 items-center justify-center rounded-full bg-slate-900 text-[11px] font-bold text-white">
              {{ auth.displayName.slice(0, 1) }}
            </span>
            <span class="hidden max-w-[76px] truncate sm:inline">{{ auth.displayName }}</span>
            <ChevronDown :size="12" class="text-slate-400" />
          </button>

          <div v-if="accountOpen" class="fixed inset-0 z-40" @click="accountOpen = false" />
          <div
            v-if="accountOpen"
            class="absolute right-0 z-50 mt-2 w-48 rounded-xl border border-slate-200 bg-white p-1.5 shadow-lg"
          >
            <RouterLink
              to="/workspace"
              class="flex items-center gap-2 rounded-lg px-3 py-2 text-xs font-medium text-slate-700 hover:bg-slate-50 hover:text-slate-950"
              @click="accountOpen = false"
            >
              <UserRound :size="14" class="text-slate-500" />
              个人中心
            </RouterLink>
            <RouterLink
              v-if="auth.isAdmin"
              to="/admin"
              class="flex items-center gap-2 rounded-lg px-3 py-2 text-xs font-medium text-slate-700 hover:bg-slate-50 hover:text-slate-950"
              @click="accountOpen = false"
            >
              <ShieldCheck :size="14" class="text-slate-500" />
              运营后台
            </RouterLink>
            <div class="my-1 border-t border-slate-100" />
            <button
              type="button"
              class="flex w-full items-center gap-2 rounded-lg px-3 py-2 text-left text-xs font-medium text-red-600 hover:bg-red-50"
              @click="handleLogout"
            >
              <LogOut :size="14" />
              退出登录
            </button>
          </div>
        </div>

        <RouterLink
          v-else
          to="/auth"
          class="inline-flex h-9 items-center rounded-full border border-slate-200 bg-white px-3.5 text-xs font-semibold text-slate-800 transition-colors hover:border-slate-900"
        >
          登录
        </RouterLink>
      </div>
    </div>
  </header>
</template>
