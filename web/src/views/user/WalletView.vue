<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { BadgeCheck, Plus, ShieldCheck, WalletCards } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import StatusPill from '@/components/StatusPill.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, createIdempotencyKey, errorMessage } from '@/api/client'
import type { WalletTransactionVO, WalletVO } from '@/types/api'
import { formatFullDate, formatMoney } from '@/utils/format'

const loading = ref(true)
const loadError = ref('')
const rechargeVisible = ref(false)
const recharging = ref(false)
const wallet = ref<WalletVO | null>(null)
const transactions = ref<WalletTransactionVO[]>([])
const rechargeForm = reactive({ amount: '1000.00' })
const filter = ref('全部')
const filters = ['全部', '充值', '冻结', '扣款', '退款', '结算']

function typeLabel(type: string): string {
  if (type.includes('RECHARGE')) return '充值'
  if (type.includes('FREEZE') || type.includes('UNFREEZE')) return '冻结'
  if (type.includes('REFUND')) return '退款'
  if (type.includes('SETTLE')) return '结算'
  if (type.includes('PAYMENT')) return '扣款'
  return type
}

function typeTone(type: string) {
  if (type.includes('REFUND') || type.includes('RECHARGE') || type.includes('SETTLE')) return 'success' as const
  if (type.includes('PAYMENT')) return 'danger' as const
  return 'warning' as const
}

const visibleTransactions = computed(() =>
  transactions.value.filter((item) => filter.value === '全部' || typeLabel(item.transactionType) === filter.value),
)

async function load(): Promise<void> {
  loading.value = true
  loadError.value = ''
  try {
    const [balance, ledger] = await Promise.all([
      apiRequest<WalletVO>('/wallet'),
      apiRequest<WalletTransactionVO[]>('/wallet/transactions?limit=50'),
    ])
    wallet.value = balance
    transactions.value = ledger
  } catch (error) {
    wallet.value = null
    transactions.value = []
    loadError.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

async function recharge(): Promise<void> {
  if (recharging.value || !/^\d+(\.\d{1,2})?$/.test(rechargeForm.amount) || Number(rechargeForm.amount) <= 0) {
    ElMessage.warning('请输入大于 0 且最多两位小数的金额')
    return
  }
  recharging.value = true
  try {
    await apiRequest<WalletVO>('/wallet/recharges', {
      method: 'POST',
      headers: { 'Idempotency-Key': createIdempotencyKey('wallet-recharge') },
      body: JSON.stringify({ amount: rechargeForm.amount }),
    })
    rechargeVisible.value = false
    ElMessage.success('充值已入账')
    await load()
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    recharging.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="space-y-6">
    <PageHeading
      eyebrow="WALLET"
      title="虚拟钱包"
      description="每笔充值、保证金冻结与担保结算都会生成独立不可篡改的资金流水。"
    >
      <template #actions>
        <button
          type="button"
          class="inline-flex items-center gap-1.5 rounded-lg bg-slate-900 px-3.5 py-2 text-xs font-semibold text-white hover:bg-slate-800"
          @click="rechargeVisible = true"
        >
          <Plus :size="14" /> 模拟充值
        </button>
      </template>
    </PageHeading>

    <template v-if="wallet">
      <div class="grid gap-4 sm:grid-cols-3">
        <div class="rounded-xl border border-slate-200/80 bg-white p-5">
          <span class="text-xs text-slate-500">可用余额</span>
          <p class="mt-2 font-mono text-2xl font-bold text-slate-900 tabular-nums">{{ formatMoney(wallet.availableBalance) }}</p>
          <span class="mt-1 block text-[11px] text-slate-400">可用于出价保证金与订单支付</span>
        </div>
        <div class="rounded-xl border border-slate-200/80 bg-white p-5">
          <span class="text-xs text-slate-500">冻结金额</span>
          <p class="mt-2 font-mono text-2xl font-bold text-amber-700 tabular-nums">{{ formatMoney(wallet.frozenBalance) }}</p>
          <span class="mt-1 block text-[11px] text-slate-400">出价保证金及待结算资金</span>
        </div>
        <div class="flex flex-col justify-between rounded-xl border border-slate-200/80 bg-slate-900 p-5 text-white">
          <div class="flex items-center justify-between text-xs text-slate-300">
            <span class="inline-flex items-center gap-1.5"><WalletCards :size="15" /> 钱包账户</span>
            <span class="inline-flex items-center gap-1 text-emerald-400"><BadgeCheck :size="14" /> 账实一致</span>
          </div>
          <p class="mt-3 font-mono text-xs text-slate-300">ID: {{ wallet.accountId }}</p>
        </div>
      </div>

      <div class="flex flex-wrap items-center justify-between gap-3">
        <div class="flex flex-wrap gap-1.5">
          <button
            v-for="item in filters"
            :key="item"
            type="button"
            class="rounded-full px-3 py-1 text-xs font-medium transition-colors"
            :class="filter === item ? 'bg-slate-900 text-white' : 'border border-slate-200 bg-white text-slate-600 hover:border-slate-400'"
            @click="filter = item"
          >
            {{ item }}
          </button>
        </div>
        <span class="inline-flex items-center gap-1 text-xs text-emerald-700">
          <ShieldCheck :size="14" /> 账本只追加不篡改
        </span>
      </div>

      <div class="overflow-hidden rounded-xl border border-slate-200/80 bg-white">
        <div class="overflow-x-auto">
          <table class="w-full text-left text-xs">
            <thead class="border-b border-slate-100 bg-slate-50 text-slate-500">
              <tr>
                <th class="px-4 py-3 font-medium">流水号</th>
                <th class="px-4 py-3 font-medium">类型</th>
                <th class="px-4 py-3 font-medium">业务单号</th>
                <th class="px-4 py-3 font-medium">可用变动</th>
                <th class="px-4 py-3 font-medium">冻结变动</th>
                <th class="px-4 py-3 font-medium">变动后余额</th>
                <th class="px-4 py-3 font-medium">时间</th>
              </tr>
            </thead>
            <tbody class="divide-y divide-slate-100">
              <tr v-for="item in visibleTransactions" :key="item.id" class="hover:bg-slate-50/70">
                <td class="px-4 py-3 font-mono text-slate-500">{{ item.id }}</td>
                <td class="px-4 py-3"><StatusPill :text="typeLabel(item.transactionType)" :tone="typeTone(item.transactionType)" /></td>
                <td class="max-w-[200px] truncate px-4 py-3 font-mono text-[11px] text-slate-500">{{ item.businessKey }}</td>
                <td class="px-4 py-3 font-mono font-semibold tabular-nums" :class="item.availableChange.startsWith('-') ? 'text-red-600' : 'text-emerald-700'">
                  {{ formatMoney(item.availableChange) }}
                </td>
                <td class="px-4 py-3 font-mono tabular-nums text-slate-700">{{ formatMoney(item.frozenChange) }}</td>
                <td class="px-4 py-3 font-mono text-[11px] tabular-nums text-slate-600">
                  可用 {{ formatMoney(item.availableAfter) }} / 冻结 {{ formatMoney(item.frozenAfter) }}
                </td>
                <td class="px-4 py-3 font-mono text-[11px] text-slate-400">{{ formatFullDate(item.createdAt) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <EmptyState v-if="!visibleTransactions.length" title="暂无流水记录" description="当前筛选条件下没有资金变动。" />
      </div>
    </template>

    <EmptyState
      v-else-if="!loading"
      title="钱包信息加载失败"
      :description="loadError || '请稍后重试。'"
      action-text="重新加载"
      @action="load"
    />

    <ElDialog v-model="rechargeVisible" title="虚拟钱包充值" width="440px">
      <div class="space-y-4">
        <p class="rounded-lg bg-slate-50 p-3 text-xs text-slate-600">
          仅用于演示与测试环境，支持防重复入账保护，不接入真实银行卡。
        </p>
        <div>
          <label class="mb-1.5 block text-xs font-semibold text-slate-700">充值金额 (¥)</label>
          <input
            v-model="rechargeForm.amount"
            inputmode="decimal"
            class="w-full rounded-lg border border-slate-300 px-3.5 py-2 font-mono text-sm outline-none focus:border-slate-900"
          />
          <div class="mt-2 flex gap-2">
            <button
              v-for="preset in ['500.00', '2000.00', '5000.00']"
              :key="preset"
              type="button"
              class="rounded-md border border-slate-200 px-2.5 py-1 font-mono text-xs text-slate-600 hover:border-slate-900"
              @click="rechargeForm.amount = preset"
            >
              +¥{{ preset }}
            </button>
          </div>
        </div>
      </div>
      <template #footer>
        <div class="flex justify-end gap-2">
          <button type="button" class="rounded-lg border border-slate-200 px-4 py-2 text-xs font-medium text-slate-700" @click="rechargeVisible = false">取消</button>
          <button type="button" :disabled="recharging" class="rounded-lg bg-slate-900 px-4 py-2 text-xs font-semibold text-white hover:bg-slate-800 disabled:opacity-50" @click="recharge">
            {{ recharging ? '入账中…' : '确认充值' }}
          </button>
        </div>
      </template>
    </ElDialog>
  </div>
</template>
