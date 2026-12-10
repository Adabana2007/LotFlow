<script setup lang="ts">
import { RouterLink, RouterView } from 'vue-router'
import PublicHeader from '@/components/PublicHeader.vue'
import BrandMark from '@/components/BrandMark.vue'
</script>

<template>
  <div class="flex min-h-screen flex-col bg-[#F8F9FA] text-slate-900">
    <PublicHeader />
    <main class="mx-auto w-full max-w-7xl flex-1 px-4 py-6 sm:px-6 sm:py-8">
      <RouterView />
    </main>
    <footer class="border-t border-slate-200/80 bg-white">
      <div class="mx-auto flex max-w-7xl flex-col gap-4 px-4 py-7 text-xs text-slate-500 sm:flex-row sm:items-center sm:justify-between sm:px-6">
        <div class="flex items-center gap-4">
          <BrandMark />
          <span class="hidden text-slate-300 sm:inline">|</span>
          <span>让每一件好物，卖出理想最高价</span>
        </div>
        <div class="flex flex-wrap items-center gap-5">
          <RouterLink to="/auctions" class="transition-colors hover:text-slate-900">实时拍卖</RouterLink>
          <RouterLink to="/seckill" class="transition-colors hover:text-slate-900">24h 限时秒杀</RouterLink>
          <RouterLink to="/shop" class="transition-colors hover:text-slate-900">精选商城</RouterLink>
          <RouterLink to="/assistant" class="transition-colors hover:text-slate-900">AI 交易顾问</RouterLink>
          <RouterLink to="/workspace/publish" class="transition-colors hover:text-slate-900">我要出售</RouterLink>
        </div>
      </div>
    </footer>
  </div>
</template>
