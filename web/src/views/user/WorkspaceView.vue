<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import {
  ArrowRight,
  Bot,
  Clock3,
  ListChecks,
  PackageOpen,
  Plus,
  Sparkles,
  WalletCards,
} from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import LotCard from '@/components/LotCard.vue'
import EmptyState from '@/components/EmptyState.vue'
import StatusPill from '@/components/StatusPill.vue'
import { apiRequest, errorMessage } from '@/api/client'
import { useAuthStore } from '@/stores/auth'
import type {
  AuctionVO,
  CursorPage,
  ListingVO,
  OrderSummaryVO,
  TodoItemVO,
  WalletVO,
} from '@/types/api'
import type { MarketLot } from '@/types/catalog'
import { listingToMarketLot } from '@/utils/catalog'
import { formatDateTime, formatMoney } from '@/utils/format'

const auth = useAuthStore()
const wallet = ref<WalletVO | null>(null)
const todos = ref<TodoItemVO[]>([])
const orders = ref<OrderSummaryVO[]>([])
const listings = ref<ListingVO[]>([])
const activeLots = ref<MarketLot[]>([])
const loading = ref(true)
const error = ref('')

const todoTypeLabels: Record<string, string> = {
  ORDER_PAYMENT: '待付款',
  SELLER_DECISION: '流拍处置',
  SELLER_SHIPMENT: '待发货',
  LISTING_CHANGES: '需修改',
}

const pendingOrderCount = computed(() =>
  orders.value.filter((order) => order.role === 'BUYER' && ['PENDING_PAYMENT', 'SECOND_CHANCE'].includes(order.status)).length,
)

const metrics = computed(() => [
  {
    label: '可用余额',
    value: wallet.value ? formatMoney(wallet.value.availableBalance) : '—',
    note: `冻结 ${wallet.value ? formatMoney(wallet.value.frozenBalance) : '—'}`,
  },
  { label: '待处理事项', value: String(todos.value.length), note: '按真实截止时间排序' },
  {
    label: '我的拍品',
    value: String(listings.value.length),
    note: `${listings.value.filter((i) => ['AUCTION_LIVE', 'SECKILL', 'SHOP'].includes(i.status)).length} 件在售`,
  },
  { label: '待付款订单', value: String(pendingOrderCount.value), note: '含第二顺位付款窗口' },
])

async function load(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const [walletResult, todoResult, orderPage, listingPage, auctionPage] = await Promise.all([
      apiRequest<WalletVO>('/wallet'),
      apiRequest<TodoItemVO[]>('/users/me/todos'),
      apiRequest<CursorPage<OrderSummaryVO>>('/orders?limit=50'),
      apiRequest<CursorPage<ListingVO>>('/listings/mine?limit=50'),
      apiRequest<CursorPage<AuctionVO>>('/auctions?limit=50'),
    ])
    wallet.value = walletResult
    todos.value = todoResult
    orders.value = orderPage.items
    listings.value = listingPage.items
    const auctionByListingId = new Map(
      auctionPage.items.filter((a) => a.sellerId === auth.user?.id).map((a) => [a.listingId, a]),
    )
    activeLots.value = listingPage.items
      .filter((l) => l.status === 'AUCTION_LIVE')
      .map((l, index) => listingToMarketLot(l, auctionByListingId.get(l.id), index))
      .slice(0, 3)
  } catch (cause) {
    error.value = errorMessage(cause)
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="space-y-6">
    <PageHeading
      eyebrow="WORKSPACE"
      :title="`${auth.displayName}，交易工作台`"
      description="个人资金、待办履约、在售拍品与 AI 助手入口统一聚合。"
    >
      <template #actions>
        <RouterLink
          to="/assistant"
          class="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-3.5 py-2 text-xs font-semibold text-slate-800 transition-colors hover:border-slate-900"
        >
          <Sparkles :size="14" class="text-red-600" /> AI 助手
        </RouterLink>
        <RouterLink
          to="/workspace/publish"
          class="inline-flex items-center gap-1.5 rounded-lg bg-slate-900 px-3.5 py-2 text-xs font-semibold text-white transition-colors hover:bg-slate-800"
        >
          <Plus :size="14" /> 发起拍卖
        </RouterLink>
      </template>
    </PageHeading>

    <section class="grid grid-cols-2 gap-4 lg:grid-cols-4">
      <div v-for="metric in metrics" :key="metric.label" class="rounded-xl border border-slate-200/80 bg-white p-4">
        <span class="text-xs font-medium text-slate-500">{{ metric.label }}</span>
        <p class="mt-2 font-mono text-xl font-bold text-slate-900 tabular-nums">
          <span v-if="loading" class="inline-block h-6 w-16 animate-pulse rounded bg-slate-100" />
          <template v-else>{{ metric.value }}</template>
        </p>
        <p class="mt-1 text-[11px] text-slate-400">{{ metric.note }}</p>
      </div>
    </section>

    <div class="grid gap-6 lg:grid-cols-12">
      <section class="rounded-xl border border-slate-200/80 bg-white p-5 lg:col-span-8">
        <div class="mb-4 flex items-center justify-between">
          <div>
            <h2 class="text-sm font-bold text-slate-900">待办事项</h2>
            <p class="text-xs text-slate-500">按截止时间优先排列，仅包含需人工响应的真实业务节点</p>
          </div>
          <StatusPill :text="todos.length ? `${todos.length} 项待办` : '已清空'" :tone="todos.length ? 'warning' : 'success'" />
        </div>

        <div v-if="todos.length" class="divide-y divide-slate-100">
          <RouterLink
            v-for="todo in todos.slice(0, 6)"
            :key="`${todo.type}-${todo.resourceId}`"
            :to="todo.route"
            class="flex items-center justify-between gap-3 py-3 transition-colors hover:bg-slate-50/70"
          >
            <div class="flex min-w-0 items-center gap-3">
              <span class="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-amber-50 text-amber-700">
                <ListChecks :size="15" />
              </span>
              <div class="min-w-0">
                <p class="truncate text-xs font-semibold text-slate-900">{{ todo.title }}</p>
                <p class="truncate text-[11px] text-slate-500">{{ todo.description }}</p>
                <span class="mt-0.5 inline-flex items-center gap-1 font-mono text-[10px] text-slate-400">
                  <Clock3 :size="11" /> {{ todo.dueAt ? formatDateTime(todo.dueAt) : '无截止时间' }}
                </span>
              </div>
            </div>
            <div class="flex shrink-0 items-center gap-2">
              <StatusPill :text="todoTypeLabels[todo.type] || '待处理'" tone="warning" />
              <ArrowRight :size="14" class="text-slate-400" />
            </div>
          </RouterLink>
        </div>

        <EmptyState
          v-else
          title="当前没有需要处理的事项"
          description="新的待付款订单、待发货提醒、流拍处置或商品修改意见会出现在这里。"
        />
      </section>

      <aside class="flex flex-col justify-between rounded-xl border border-slate-200/80 bg-slate-900 p-5 text-white lg:col-span-4">
        <div>
          <div class="flex items-center justify-between">
            <span class="inline-flex items-center gap-1.5 text-sm font-bold">
              <Bot :size="16" /> AI 智能助手
            </span>
          </div>
          <p class="mt-3 text-xs leading-relaxed text-slate-300">
            随时询问保证金与流拍规则、查询个人拍品和钱包余额，或快速发起需本人确认的草稿改价。
          </p>
        </div>
        <div class="mt-5 space-y-2">
          <RouterLink
            to="/assistant"
            class="flex w-full items-center justify-center gap-1.5 rounded-lg bg-white py-2 text-xs font-semibold text-slate-900 transition-colors hover:bg-slate-100"
          >
            打开 AI 助手 <ArrowRight :size="13" />
          </RouterLink>
          <RouterLink
            to="/workspace/listings"
            class="flex w-full items-center justify-center rounded-lg border border-white/20 py-2 text-xs font-medium text-slate-200 transition-colors hover:bg-white/10"
          >
            查看单品 AI 经营分析
          </RouterLink>
        </div>
      </aside>
    </div>

    <section class="space-y-4">
      <div class="flex items-center justify-between">
        <h2 class="text-sm font-bold text-slate-900">我正在拍卖的拍品</h2>
        <RouterLink to="/workspace/listings" class="inline-flex items-center gap-1 text-xs font-medium text-slate-600 hover:text-slate-900">
          管理全部拍品 <ArrowRight :size="13" />
        </RouterLink>
      </div>
      <div v-if="activeLots.length" class="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
        <LotCard v-for="lot in activeLots" :key="lot.id" :lot="lot" compact />
      </div>
      <EmptyState
        v-else
        :title="error ? '工作台数据读取失败' : '暂无进行中的拍卖'"
        :description="error || '商品通过审核并排期开拍后会实时显示在这里。'"
        :action-text="error ? '重新加载' : ''"
        @action="load"
      />
    </section>

    <div class="grid gap-4 sm:grid-cols-2">
      <RouterLink to="/wallet" class="flex items-center justify-between rounded-xl border border-slate-200/80 bg-white p-4 transition-colors hover:border-slate-400">
        <div class="flex items-center gap-3">
          <WalletCards :size="18" class="text-slate-700" />
          <div>
            <p class="text-xs font-bold text-slate-900">虚拟钱包与流水</p>
            <p class="text-[11px] text-slate-500">查看可用/冻结余额、充值及不可变账本</p>
          </div>
        </div>
        <ArrowRight :size="15" class="text-slate-400" />
      </RouterLink>
      <RouterLink to="/workspace/listings" class="flex items-center justify-between rounded-xl border border-slate-200/80 bg-white p-4 transition-colors hover:border-slate-400">
        <div class="flex items-center gap-3">
          <PackageOpen :size="18" class="text-slate-700" />
          <div>
            <p class="text-xs font-bold text-slate-900">完整拍品生命周期</p>
            <p class="text-[11px] text-slate-500">草稿、审核、排期与流拍处置一站管理</p>
          </div>
        </div>
        <ArrowRight :size="15" class="text-slate-400" />
      </RouterLink>
    </div>
  </div>
</template>
