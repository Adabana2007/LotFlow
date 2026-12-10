<script setup lang="ts">
import { RouterLink, RouterView } from 'vue-router'
import PublicHeader from '@/components/PublicHeader.vue'
import BrandMark from '@/components/BrandMark.vue'
</script>

<template>
  <div class="flex min-h-screen flex-col bg-slate-50 text-slate-900">
    <PublicHeader />
    <main class="mx-auto w-full max-w-7xl flex-1 px-4 py-8 sm:px-6">
      <RouterView />
    </main>
    <footer class="border-t border-slate-200/80 bg-white">
      <div class="mx-auto flex max-w-7xl flex-col gap-4 px-4 py-6 text-xs text-slate-500 sm:flex-row sm:items-center sm:justify-between sm:px-6">
        <div class="flex items-center gap-4">
          <BrandMark />
          <span class="hidden text-slate-300 sm:inline">|</span>
          <span>实时竞拍 · 单库存多渠道流转 · AI 交易助手</span>
        </div>
        <div class="flex flex-wrap items-center gap-4">
          <RouterLink to="/auctions" class="transition-colors hover:text-slate-900">拍卖大厅</RouterLink>
          <RouterLink to="/seckill" class="transition-colors hover:text-slate-900">24h 秒杀</RouterLink>
          <RouterLink to="/shop" class="transition-colors hover:text-slate-900">一口价商城</RouterLink>
          <RouterLink to="/search" class="transition-colors hover:text-slate-900">AI 语义找物</RouterLink>
          <RouterLink to="/assistant" class="transition-colors hover:text-slate-900">AI 助手</RouterLink>
        </div>
      </div>
    </footer>
  </div>
</template>
