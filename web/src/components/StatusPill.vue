<script setup lang="ts">
import { computed } from 'vue'

type PillTone = 'neutral' | 'success' | 'warning' | 'danger' | 'auction' | 'seckill' | 'shop' | 'dark'

const props = withDefaults(
  defineProps<{
    text: string
    tone?: PillTone
    dot?: boolean
  }>(),
  { tone: 'neutral', dot: false },
)

const toneClasses = computed(() => {
  const map: Record<PillTone, string> = {
    neutral: 'bg-slate-100 text-slate-700 ring-slate-200/80',
    success: 'bg-emerald-50 text-emerald-700 ring-emerald-200/80',
    warning: 'bg-amber-50 text-amber-800 ring-amber-200/80',
    danger: 'bg-red-50 text-red-700 ring-red-200/80',
    auction: 'bg-red-50 text-red-700 ring-red-200/80',
    seckill: 'bg-amber-50 text-amber-800 ring-amber-200/80',
    shop: 'bg-slate-100 text-slate-800 ring-slate-300/80',
    dark: 'bg-slate-900 text-white ring-slate-900',
  }
  return map[props.tone]
})

const dotClasses = computed(() => {
  const map: Record<PillTone, string> = {
    neutral: 'bg-slate-400',
    success: 'bg-emerald-500',
    warning: 'bg-amber-500',
    danger: 'bg-red-600',
    auction: 'bg-red-600 animate-pulse',
    seckill: 'bg-amber-500',
    shop: 'bg-slate-600',
    dark: 'bg-emerald-400',
  }
  return map[props.tone]
})
</script>

<template>
  <span
    class="inline-flex items-center gap-1.5 rounded-full px-2.5 py-0.5 text-xs font-medium ring-1 ring-inset whitespace-nowrap"
    :class="toneClasses"
  >
    <span v-if="dot" class="h-1.5 w-1.5 rounded-full" :class="dotClasses" />
    {{ text }}
  </span>
</template>
