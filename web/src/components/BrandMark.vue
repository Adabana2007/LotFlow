<script setup lang="ts">
import { RouterLink } from 'vue-router'

withDefaults(
  defineProps<{
    light?: boolean
    compact?: boolean
  }>(),
  { light: false, compact: false },
)
</script>

<template>
  <RouterLink
    to="/"
    class="inline-flex items-center gap-2.5 select-none transition-opacity hover:opacity-85"
    :class="light ? 'text-white' : 'text-slate-900'"
  >
    <span
      class="inline-flex h-7 w-7 items-center justify-center rounded-md font-mono text-xs font-bold tracking-tight"
      :class="light ? 'bg-white text-slate-950' : 'bg-slate-900 text-white'"
    >
      LF
    </span>
    <span v-if="!compact" class="text-[15px] font-bold tracking-[0.12em]">
      LOTFLOW
    </span>
  </RouterLink>
</template>
