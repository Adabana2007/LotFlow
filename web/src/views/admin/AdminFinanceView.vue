<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { Search } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import StatusPill from '@/components/StatusPill.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type { CursorPage, WalletReconciliationVO, WalletTransactionVO } from '@/types/api'
import { formatFullDate, formatMoney } from '@/utils/format'

const loading = ref(true)
const loadError = ref('')
const rows = ref<WalletTransactionVO[]>([])
const reconciliations = ref<WalletReconciliationVO[]>([])
const search = ref('')

const inconsistent = computed(() => reconciliations.value.filter((row) => !row.consistent))
const visible = computed(() =>
  rows.value.filter((row) =>
    `${row.id}${row.businessKey}${row.transactionType}`.toLowerCase().includes(search.value.trim().toLowerCase()),
  ),
)

async function load(): Promise<void> {
  loading.value = true
  loadError.value = ''
  try {
    const [txPage, accounts] = await Promise.all([
      apiRequest<CursorPage<WalletTransactionVO>>('/admin/wallet-transactions?limit=100'),
      apiRequest<WalletReconciliationVO[]>('/admin/finance/reconciliation?limit=100'),
    ])
    rows.value = txPage.items
    reconciliations.value = accounts
  } catch (error) {
    loadError.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="space-y-6">
    <PageHeading eyebrow="FINANCIAL AUDIT" title="资金审计与账实对账" description="逐账户比对钱包当前余额与最后一笔不可变流水快照，确保账实一致。">
      <template #actions>
        <StatusPill :text="inconsistent.length ? `${inconsistent.length} 账户差异` : '全部账户对账一致'" :tone="inconsistent.length ? 'danger' : 'success'" dot />
      </template>
    </PageHeading>

    <section class="overflow-hidden rounded-xl border border-slate-200/80 bg-white">
      <div class="border-b border-slate-100 px-5 py-3.5">
        <h2 class="text-sm font-bold text-slate-900">账户余额与流水对账表 ({{ reconciliations.length }})</h2>
      </div>
      <div class="overflow-x-auto">
        <table class="w-full text-left text-xs">
          <thead class="border-b border-slate-100 bg-slate-50 text-slate-500">
            <tr>
              <th class="px-4 py-3 font-medium">账户代码</th>
              <th class="px-4 py-3 font-medium">归属类型</th>
              <th class="px-4 py-3 font-medium">当前可用</th>
              <th class="px-4 py-3 font-medium">流水可用</th>
              <th class="px-4 py-3 font-medium">当前冻结</th>
              <th class="px-4 py-3 font-medium">差异</th>
              <th class="px-4 py-3 font-medium">结果</th>
            </tr>
          </thead>
          <tbody class="divide-y divide-slate-100">
            <tr v-for="acc in reconciliations" :key="acc.accountId" :class="!acc.consistent ? 'bg-red-50/60' : 'hover:bg-slate-50'">
              <td class="px-4 py-3 font-mono font-semibold text-slate-800">{{ acc.accountCode }}</td>
              <td class="px-4 py-3 text-slate-600">{{ acc.ownerType }}</td>
              <td class="px-4 py-3 font-mono tabular-nums">{{ formatMoney(acc.availableBalance) }}</td>
              <td class="px-4 py-3 font-mono tabular-nums">{{ formatMoney(acc.ledgerAvailableBalance) }}</td>
              <td class="px-4 py-3 font-mono tabular-nums">{{ formatMoney(acc.frozenBalance) }}</td>
              <td class="px-4 py-3 font-mono tabular-nums">{{ formatMoney(acc.difference) }}</td>
              <td class="px-4 py-3"><StatusPill :text="acc.consistent ? '一致' : '异常'" :tone="acc.consistent ? 'success' : 'danger'" /></td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>

    <div class="flex items-center justify-between">
      <h2 class="text-sm font-bold text-slate-900">全平台资金流水 ({{ visible.length }})</h2>
      <label class="relative">
        <Search :size="14" class="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-slate-400" />
        <input v-model="search" placeholder="搜索流水号或业务单号" class="h-8 w-56 rounded-lg border border-slate-200 bg-white pr-3 pl-8 text-xs outline-none focus:border-slate-900" />
      </label>
    </div>

    <div class="overflow-hidden rounded-xl border border-slate-200/80 bg-white">
      <div class="overflow-x-auto">
        <table class="w-full text-left text-xs">
          <thead class="border-b border-slate-100 bg-slate-50 text-slate-500">
            <tr>
              <th class="px-4 py-3 font-medium">流水号</th>
              <th class="px-4 py-3 font-medium">业务类型</th>
              <th class="px-4 py-3 font-medium">业务单号</th>
              <th class="px-4 py-3 font-medium">可用变动</th>
              <th class="px-4 py-3 font-medium">冻结变动</th>
              <th class="px-4 py-3 font-medium">时间</th>
            </tr>
          </thead>
          <tbody class="divide-y divide-slate-100">
            <tr v-for="row in visible" :key="row.id" class="hover:bg-slate-50">
              <td class="px-4 py-3 font-mono text-slate-500">{{ row.id }}</td>
              <td class="px-4 py-3 font-mono text-[11px] font-semibold text-slate-800">{{ row.transactionType }}</td>
              <td class="max-w-[200px] truncate px-4 py-3 font-mono text-[11px] text-slate-500">{{ row.businessKey }}</td>
              <td class="px-4 py-3 font-mono font-semibold tabular-nums" :class="row.availableChange.startsWith('-') ? 'text-red-600' : 'text-emerald-700'">{{ formatMoney(row.availableChange) }}</td>
              <td class="px-4 py-3 font-mono tabular-nums text-slate-700">{{ formatMoney(row.frozenChange) }}</td>
              <td class="px-4 py-3 font-mono text-[11px] text-slate-400">{{ formatFullDate(row.createdAt) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <EmptyState v-if="!visible.length && !loading" title="暂无流水记录" :description="loadError || '暂无数据。'" />
    </div>
  </div>
</template>
