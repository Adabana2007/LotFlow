<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { AlertTriangle, RefreshCw, Search } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import StatusPill from '@/components/StatusPill.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type { InventoryDiagnosticVO } from '@/types/api'
import { formatFullDate, sourceText, statusText } from '@/utils/format'

const loading = ref(true)
const releasingId = ref('')
const loadError = ref('')
const rows = ref<InventoryDiagnosticVO[]>([])
const search = ref('')

const visible = computed(() =>
  rows.value.filter((row) =>
    `${row.orderNo}${row.listingTitle}${row.listingId}`.toLowerCase().includes(search.value.trim().toLowerCase()),
  ),
)

function overdueText(seconds: number): string {
  if (seconds < 60) return `${seconds} 秒`
  if (seconds < 3600) return `${Math.floor(seconds / 60)} 分钟`
  return `${Math.floor(seconds / 3600)} 小时 ${Math.floor((seconds % 3600) / 60)} 分`
}

async function load(): Promise<void> {
  loading.value = true
  loadError.value = ''
  try {
    rows.value = await apiRequest<InventoryDiagnosticVO[]>('/admin/inventory-diagnostics?limit=100')
  } catch (error) {
    loadError.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

async function release(row: InventoryDiagnosticVO): Promise<void> {
  if (releasingId.value) return
  try {
    await ElMessageBox.confirm(`将对订单 ${row.orderNo} 重放统一超时释放状态机，确认执行？`, '执行库存释放补偿', {
      confirmButtonText: '确认执行',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  releasingId.value = row.orderId
  try {
    await apiRequest<void>(`/admin/inventory-diagnostics/${row.orderId}/releases`, { method: 'POST' })
    ElMessage.success('库存释放补偿已执行')
    await load()
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    releasingId.value = ''
  }
}

onMounted(load)
</script>

<template>
  <div class="space-y-5">
    <PageHeading eyebrow="INVENTORY DIAGNOSTICS" title="库存释放诊断" description="检测超过付款时限但仍锁定库存的订单，并通过统一订单状态机安全补偿释放。">
      <template #actions>
        <button type="button" :disabled="loading" class="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 hover:border-slate-900" @click="load">
          <RefreshCw :size="13" /> 刷新诊断
        </button>
      </template>
    </PageHeading>

    <div class="flex justify-end">
      <label class="relative">
        <Search :size="14" class="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-slate-400" />
        <input v-model="search" placeholder="搜索订单号或商品" class="h-8 w-56 rounded-lg border border-slate-200 bg-white pr-3 pl-8 text-xs outline-none focus:border-slate-900" />
      </label>
    </div>

    <div class="overflow-hidden rounded-xl border border-slate-200/80 bg-white">
      <div class="overflow-x-auto">
        <table class="w-full text-left text-xs">
          <thead class="border-b border-slate-100 bg-slate-50 text-slate-500">
            <tr>
              <th class="px-4 py-3 font-medium">订单</th>
              <th class="px-4 py-3 font-medium">拍品</th>
              <th class="px-4 py-3 font-medium">渠道</th>
              <th class="px-4 py-3 font-medium">状态</th>
              <th class="px-4 py-3 font-medium">截止时间</th>
              <th class="px-4 py-3 font-medium">已超时</th>
              <th class="px-4 py-3 text-right font-medium">操作</th>
            </tr>
          </thead>
          <tbody class="divide-y divide-slate-100">
            <tr v-for="row in visible" :key="row.orderId" class="hover:bg-slate-50">
              <td class="px-4 py-3 font-mono font-semibold text-slate-800">{{ row.orderNo }}</td>
              <td class="px-4 py-3 text-slate-700">{{ row.listingTitle }}</td>
              <td class="px-4 py-3"><StatusPill :text="sourceText(row.sourceType)" :tone="row.sourceType === 'SECKILL' ? 'seckill' : 'auction'" /></td>
              <td class="px-4 py-3">{{ statusText(row.orderStatus) }}</td>
              <td class="px-4 py-3 font-mono text-[11px] text-slate-400">{{ formatFullDate(row.deadline) }}</td>
              <td class="px-4 py-3 font-mono text-red-600"><span class="inline-flex items-center gap-1"><AlertTriangle :size="12" />{{ overdueText(row.overdueSeconds) }}</span></td>
              <td class="px-4 py-3 text-right">
                <button type="button" :disabled="Boolean(releasingId)" class="rounded-lg border border-slate-300 px-3 py-1 text-xs font-medium text-slate-800 hover:border-slate-900" @click="release(row)">
                  {{ releasingId === row.orderId ? '执行中…' : '补偿释放' }}
                </button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <EmptyState v-if="!visible.length && !loading" title="所有库存状态健康" :description="loadError || '当前没有超时未释放的预占库存。'" />
    </div>
  </div>
</template>
