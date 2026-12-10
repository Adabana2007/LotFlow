<script setup lang="ts">
import { ArrowRight, Gavel, Store, Zap } from 'lucide-vue-next'

const stages = [
  {
    step: '01',
    title: '公开拍卖',
    desc: '起拍价入场 · 防狙击延拍 · 保证金护航',
    icon: Gavel,
    accent: 'text-red-600 bg-red-50',
  },
  {
    step: '02',
    title: '24h 秒杀',
    desc: '流拍自动降级 · 免保证金 · 15 分钟锁库存',
    icon: Zap,
    accent: 'text-amber-700 bg-amber-50',
  },
  {
    step: '03',
    title: '30d 商城',
    desc: '单件一口价 · 无购物车 · 钱包担保结算',
    icon: Store,
    accent: 'text-slate-700 bg-slate-100',
  },
]
</script>

<template>
  <div class="grid gap-3 sm:grid-cols-3">
    <div
      v-for="(stage, idx) in stages"
      :key="stage.step"
      class="relative rounded-xl border border-slate-200 bg-slate-50/70 p-4"
    >
      <div class="flex items-center justify-between">
        <span class="inline-flex h-8 w-8 items-center justify-center rounded-lg" :class="stage.accent">
          <component :is="stage.icon" :size="16" />
        </span>
        <span class="font-mono text-xs font-semibold text-slate-400">{{ stage.step }}</span>
      </div>
      <h3 class="mt-3 text-sm font-semibold text-slate-900">{{ stage.title }}</h3>
      <p class="mt-1 text-xs leading-relaxed text-slate-500">{{ stage.desc }}</p>
      <ArrowRight
        v-if="idx < stages.length - 1"
        :size="14"
        class="pointer-events-none absolute top-1/2 -right-2.5 hidden -translate-y-1/2 text-slate-300 sm:block"
      />
    </div>
  </div>
</template>
