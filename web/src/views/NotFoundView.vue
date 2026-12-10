<script setup lang="ts">
import { RouterLink } from 'vue-router'
import { ArrowLeft } from 'lucide-vue-next'
</script>

<template>
  <div class="flex min-h-screen flex-col items-center justify-center bg-slate-50 px-6 text-center">
    <p class="font-mono text-xs font-semibold tracking-[0.2em] text-slate-400">404 · NOT FOUND</p>
    <h1 class="mt-3 text-3xl font-bold tracking-tight text-slate-900">页面不存在或已迁移</h1>
    <p class="mt-2 max-w-md text-sm text-slate-500">
      你访问的拍品或功能页面不存在，请返回拍场大厅或进入交易工作台。
    </p>
    <div class="mt-6 flex items-center gap-3">
      <RouterLink
        to="/"
        class="inline-flex items-center gap-1.5 rounded-lg bg-slate-900 px-4 py-2 text-xs font-semibold text-white transition-colors hover:bg-slate-800"
      >
        <ArrowLeft :size="14" /> 返回首页
      </RouterLink>
      <RouterLink
        to="/auctions"
        class="inline-flex items-center rounded-lg border border-slate-300 bg-white px-4 py-2 text-xs font-semibold text-slate-700 transition-colors hover:border-slate-900"
      >
        浏览拍场
      </RouterLink>
    </div>
  </div>
</template>
