<script setup lang="ts">
import { computed, ref } from 'vue'
import { useIntervalFn } from '@vueuse/core'

const props = withDefaults(
  defineProps<{
    deadline?: string | null
    large?: boolean
  }>(),
  { deadline: null, large: false },
)

const now = ref(Date.now())
useIntervalFn(() => {
  now.value = Date.now()
}, 1000)

const remainingMs = computed(() => {
  if (!props.deadline) return null
  const target = new Date(props.deadline).getTime()
  if (!Number.isFinite(target)) return null
  return Math.max(0, target - now.value)
})

const isUrgent = computed(() => remainingMs.value !== null && remainingMs.value > 0 && remainingMs.value <= 2 * 60_000)

const formatted = computed(() => {
  if (remainingMs.value === null) return '—'
  if (remainingMs.value <= 0) return '已截止'
  const totalSec = Math.floor(remainingMs.value / 1000)
  const days = Math.floor(totalSec / 86400)
  const hours = Math.floor((totalSec % 86400) / 3600)
  const minutes = Math.floor((totalSec % 3600) / 60)
  const seconds = totalSec % 60
  const pad = (n: number) => String(n).padStart(2, '0')
  if (days > 0) return `${days}天 ${pad(hours)}:${pad(minutes)}:${pad(seconds)}`
  return `${pad(hours)}:${pad(minutes)}:${pad(seconds)}`
})
</script>

<template>
  <span
    class="font-mono tabular-nums tracking-tight"
    :class="[
      large ? 'text-xl font-bold' : 'text-xs font-semibold',
      isUrgent ? 'text-red-600' : remainingMs === 0 ? 'text-slate-400' : 'text-slate-900',
    ]"
  >
    {{ formatted }}
  </span>
</template>
