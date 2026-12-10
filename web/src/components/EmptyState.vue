<script setup lang="ts">
import { Inbox } from 'lucide-vue-next'

withDefaults(
  defineProps<{
    title: string
    description?: string
    actionText?: string
  }>(),
  { description: '', actionText: '' },
)

const emit = defineEmits<{ (e: 'action'): void }>()
</script>

<template>
  <div class="flex flex-col items-center justify-center rounded-xl border border-dashed border-slate-200 bg-white px-6 py-12 text-center">
    <div class="mb-3 flex h-11 w-11 items-center justify-center rounded-full bg-slate-100 text-slate-500">
      <Inbox :size="20" />
    </div>
    <p class="text-sm font-semibold text-slate-900">{{ title }}</p>
    <p v-if="description" class="mt-1.5 max-w-md text-xs leading-relaxed text-slate-500">
      {{ description }}
    </p>
    <button
      v-if="actionText"
      type="button"
      class="mt-4 inline-flex items-center rounded-lg border border-slate-300 bg-white px-3.5 py-1.5 text-xs font-medium text-slate-700 transition-colors hover:border-slate-900 hover:text-slate-900"
      @click="emit('action')"
    >
      {{ actionText }}
    </button>
  </div>
</template>
