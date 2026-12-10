<script setup lang="ts">
import { computed } from 'vue'
import { RouterView, useRoute } from 'vue-router'
import PublicHeader from '@/components/PublicHeader.vue'
import UserSidebar from '@/components/UserSidebar.vue'

const route = useRoute()
const isCopilotFullCanvas = computed(() => route.name === 'assistant')
</script>

<template>
  <div class="flex min-h-screen flex-col bg-slate-50 text-slate-900">
    <PublicHeader />
    <div v-if="isCopilotFullCanvas" class="flex flex-1 flex-col overflow-hidden">
      <RouterView />
    </div>
    <div v-else class="mx-auto flex w-full max-w-7xl flex-1 flex-col gap-6 px-4 py-8 sm:px-6 lg:flex-row">
      <UserSidebar />
      <main class="min-w-0 flex-1">
        <RouterView />
      </main>
    </div>
  </div>
</template>
