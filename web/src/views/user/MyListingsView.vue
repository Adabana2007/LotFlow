<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { Clock3, Plus, RefreshCw } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import StatusPill from '@/components/StatusPill.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type { CursorPage, ListingVO } from '@/types/api'
import { categoryText, conditionText, formatDateTime, formatMoney, statusText } from '@/utils/format'

type FilterValue = 'ALL' | 'DRAFT' | 'REVIEW' | 'READY' | 'LIVE' | 'DECISION' | 'DOWNGRADE' | 'ENDED'

const loading = ref(true)
const loadingMore = ref(false)
const error = ref('')
const listings = ref<ListingVO[]>([])
const nextCursor = ref<string | null>(null)
const active = ref<FilterValue>('ALL')

const filters: { value: FilterValue; label: string }[] = [
  { value: 'ALL', label: '全部' },
  { value: 'DRAFT', label: '草稿' },
  { value: 'REVIEW', label: '审核中' },
  { value: 'READY', label: '待排期' },
  { value: 'LIVE', label: '拍卖中' },
  { value: 'DECISION', label: '待处置' },
  { value: 'DOWNGRADE', label: '秒杀/商城' },
  { value: 'ENDED', label: '已结束' },
]

const endedStatuses = new Set(['COMPLETED', 'DISPUTED', 'RETURNED', 'CANCELLED', 'UNSOLD', 'SOLD_PENDING_PAYMENT', 'ORDER_FULFILLING'])

function matchesFilter(listing: ListingVO): boolean {
  if (active.value === 'ALL') return true
  if (active.value === 'DRAFT') return listing.status === 'DRAFT'
  if (active.value === 'REVIEW') return ['PENDING_REVIEW', 'CHANGES_REQUIRED', 'REJECTED'].includes(listing.status)
  if (active.value === 'READY') return listing.status === 'APPROVED'
  if (active.value === 'LIVE') return ['SCHEDULED', 'AUCTION_LIVE'].includes(listing.status)
  if (active.value === 'DECISION') return listing.status === 'WAITING_SELLER_DECISION'
  if (active.value === 'DOWNGRADE') return ['SECKILL', 'SHOP'].includes(listing.status)
  return endedStatuses.has(listing.status)
}

const visible = computed(() => listings.value.filter(matchesFilter))

async function load(reset = true): Promise<void> {
  if (reset) {
    loading.value = true
    listings.value = []
    nextCursor.value = null
  } else {
    loadingMore.value = true
  }
  error.value = ''
  try {
    const cursor = !reset && nextCursor.value ? `&cursor=${encodeURIComponent(nextCursor.value)}` : ''
    const page = await apiRequest<CursorPage<ListingVO>>(`/listings/mine?limit=30${cursor}`)
    listings.value = reset ? page.items : [...listings.value, ...page.items]
    nextCursor.value = page.nextCursor
  } catch (cause) {
    error.value = errorMessage(cause)
  } finally {
    loading.value = false
    loadingMore.value = false
  }
}

onMounted(() => load(true))
</script>

<template>
  <div class="space-y-5">
    <PageHeading eyebrow="MY LISTINGS" title="我的拍品" description="完整追踪从草稿、审核、排期开拍到流拍处置或成交的每一件商品。">
      <template #actions>
        <RouterLink to="/workspace/publish" class="inline-flex items-center gap-1.5 rounded-lg bg-slate-900 px-3.5 py-2 text-xs font-semibold text-white hover:bg-slate-800">
          <Plus :size="14" /> 发起拍卖
        </RouterLink>
      </template>
    </PageHeading>

    <div class="flex flex-wrap items-center justify-between gap-3">
      <div class="flex flex-wrap gap-1.5">
        <button
          v-for="f in filters"
          :key="f.value"
          type="button"
          class="rounded-full px-3 py-1 text-xs font-medium"
          :class="active === f.value ? 'bg-slate-900 text-white' : 'border border-slate-200 bg-white text-slate-600'"
          @click="active = f.value"
        >
          {{ f.label }}
        </button>
      </div>
      <button type="button" class="inline-flex items-center gap-1 rounded-lg border border-slate-200 bg-white px-3 py-1.5 text-xs text-slate-600 hover:border-slate-400" @click="load(true)">
        <RefreshCw :size="13" /> 刷新
      </button>
    </div>

    <div class="overflow-hidden rounded-xl border border-slate-200/80 bg-white">
      <div v-if="visible.length" class="overflow-x-auto">
        <table class="w-full text-left text-xs">
          <thead class="border-b border-slate-100 bg-slate-50 text-slate-500">
            <tr>
              <th class="px-5 py-3 font-medium">拍品</th>
              <th class="px-4 py-3 font-medium">价格链（起拍 / 秒杀 / 商城）</th>
              <th class="px-4 py-3 font-medium">状态</th>
              <th class="px-4 py-3 font-medium">更新时间</th>
              <th class="px-5 py-3 text-right font-medium">操作</th>
            </tr>
          </thead>
          <tbody class="divide-y divide-slate-100">
            <tr v-for="listing in visible" :key="listing.id" class="hover:bg-slate-50/70">
              <td class="px-5 py-3.5">
                <p class="font-semibold text-slate-900">{{ listing.title }}</p>
                <span class="font-mono text-[11px] text-slate-400">
                  #{{ listing.id }} · {{ categoryText(listing.categoryCode) }} · {{ conditionText(listing.conditionCode) }}
                </span>
                <p v-if="listing.rejectionReason" class="mt-1 text-[11px] text-red-600">审核意见：{{ listing.rejectionReason }}</p>
              </td>
              <td class="px-4 py-3.5 font-mono tabular-nums text-slate-700">
                {{ formatMoney(listing.startPrice) }} / {{ listing.seckillPrice ? formatMoney(listing.seckillPrice) : '—' }} / {{ listing.shopPrice ? formatMoney(listing.shopPrice) : '—' }}
              </td>
              <td class="px-4 py-3.5">
                <StatusPill
                  :text="statusText(listing.status)"
                  :tone="listing.status === 'REJECTED' ? 'danger' : ['WAITING_SELLER_DECISION', 'CHANGES_REQUIRED'].includes(listing.status) ? 'warning' : 'success'"
                />
              </td>
              <td class="px-4 py-3.5 font-mono text-[11px] text-slate-400">
                <span class="inline-flex items-center gap-1"><Clock3 :size="11" />{{ formatDateTime(listing.updatedAt) }}</span>
              </td>
              <td class="px-5 py-3.5 text-right">
                <div class="inline-flex items-center gap-1.5">
                  <RouterLink :to="`/workspace/listings/${listing.id}`" class="rounded-lg border border-slate-200 px-2.5 py-1 text-xs font-medium text-slate-700 hover:border-slate-900">
                    管理
                  </RouterLink>
                  <RouterLink
                    v-if="listing.status === 'WAITING_SELLER_DECISION'"
                    :to="`/workspace/listings/${listing.id}/unsold`"
                    class="rounded-lg bg-amber-600 px-2.5 py-1 text-xs font-semibold text-white hover:bg-amber-700"
                  >
                    流拍处置
                  </RouterLink>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <EmptyState
        v-else-if="!loading"
        :title="error ? '读取失败' : '当前筛选下没有拍品'"
        :description="error || '创建草稿并提交审核后，拍品将出现在这里。'"
        :action-text="error ? '重试' : ''"
        @action="load(true)"
      />
    </div>

    <div v-if="nextCursor" class="flex justify-center">
      <button type="button" :disabled="loadingMore" class="rounded-lg border border-slate-200 bg-white px-4 py-2 text-xs font-medium text-slate-700 hover:border-slate-900" @click="load(false)">
        {{ loadingMore ? '加载中…' : '加载更多' }}
      </button>
    </div>
  </div>
</template>
