<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { Clock3, Search } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import StatusPill from '@/components/StatusPill.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type { CursorPage, ReviewTaskVO } from '@/types/api'
import { formatDateTime, statusText } from '@/utils/format'

const loading = ref(true)
const loadError = ref('')
const tasks = ref<ReviewTaskVO[]>([])
const risk = ref('全部')
const search = ref('')
const riskOptions = ['全部', '高风险', '中风险', '低风险']

const visible = computed(() =>
  tasks.value.filter((task) => {
    const riskMatch =
      risk.value === '全部' ||
      (risk.value === '高风险' && task.riskLevel === 'HIGH') ||
      (risk.value === '中风险' && task.riskLevel === 'MEDIUM') ||
      (risk.value === '低风险' && task.riskLevel === 'LOW')
    return riskMatch && `${task.id}${task.listingId}${task.sellerId}`.includes(search.value.trim())
  }),
)

async function load(): Promise<void> {
  loading.value = true
  loadError.value = ''
  try {
    const page = await apiRequest<CursorPage<ReviewTaskVO>>('/admin/review-tasks?limit=50')
    tasks.value = page.items
  } catch (error) {
    loadError.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="space-y-5">
    <PageHeading eyebrow="CONTENT REVIEW" title="商品审核队列" description="规则与 AI 风险提示用于优先排序，所有通过、驳回或修改决定均由人工提交。">
      <template #actions><StatusPill text="人工最终决定" tone="warning" /></template>
    </PageHeading>

    <div class="flex flex-wrap items-center justify-between gap-3">
      <div class="flex gap-1.5">
        <button
          v-for="item in riskOptions"
          :key="item"
          type="button"
          class="rounded-full px-3 py-1 text-xs font-medium"
          :class="risk === item ? 'bg-slate-900 text-white' : 'border border-slate-200 bg-white text-slate-600'"
          @click="risk = item"
        >
          {{ item }}
        </button>
      </div>
      <label class="relative">
        <Search :size="14" class="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-slate-400" />
        <input v-model="search" placeholder="搜索任务或拍品 ID" class="h-8 w-52 rounded-lg border border-slate-200 bg-white pr-3 pl-8 text-xs outline-none focus:border-slate-900" />
      </label>
    </div>

    <div class="overflow-hidden rounded-xl border border-slate-200/80 bg-white">
      <div class="overflow-x-auto">
        <table class="w-full text-left text-xs">
          <thead class="border-b border-slate-100 bg-slate-50 text-slate-500">
            <tr>
              <th class="px-4 py-3 font-medium">任务</th>
              <th class="px-4 py-3 font-medium">拍品 / 卖家</th>
              <th class="px-4 py-3 font-medium">风险等级</th>
              <th class="px-4 py-3 font-medium">AI 风险摘要</th>
              <th class="px-4 py-3 font-medium">提交时间</th>
              <th class="px-4 py-3 text-right font-medium">操作</th>
            </tr>
          </thead>
          <tbody class="divide-y divide-slate-100">
            <tr v-for="task in visible" :key="task.id" :class="task.riskLevel === 'HIGH' ? 'bg-red-50/40' : 'hover:bg-slate-50'">
              <td class="px-4 py-3 font-mono font-semibold text-slate-700">R-{{ task.id }}</td>
              <td class="px-4 py-3">
                <p class="font-semibold text-slate-900">拍品 #{{ task.listingId }}</p>
                <span class="font-mono text-[11px] text-slate-400">卖家 {{ task.sellerId }}</span>
              </td>
              <td class="px-4 py-3">
                <StatusPill :text="statusText(task.riskLevel)" :tone="task.riskLevel === 'HIGH' ? 'danger' : task.riskLevel === 'MEDIUM' ? 'warning' : 'success'" />
              </td>
              <td class="max-w-xs truncate px-4 py-3 text-slate-600">{{ task.evidenceSummary || '暂无风险摘要' }}</td>
              <td class="px-4 py-3 font-mono text-[11px] text-slate-400">
                <span class="inline-flex items-center gap-1"><Clock3 :size="11" />{{ formatDateTime(task.createdAt) }}</span>
              </td>
              <td class="px-4 py-3 text-right">
                <RouterLink v-if="task.status !== 'COMPLETED'" :to="`/admin/reviews/${task.id}`" class="rounded-lg bg-slate-900 px-3 py-1 text-xs font-semibold text-white hover:bg-slate-800">审核</RouterLink>
                <span v-else class="text-slate-400">已完成</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <EmptyState v-if="!visible.length && !loading" title="暂无审核任务" :description="loadError || '队列已清空。'" :action-text="loadError ? '重试' : ''" @action="load" />
    </div>
  </div>
</template>
