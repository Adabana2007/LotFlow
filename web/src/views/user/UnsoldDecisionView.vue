<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Archive, Gavel, TimerReset, Zap } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import CountdownText from '@/components/CountdownText.vue'
import StatusPill from '@/components/StatusPill.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type { ListingVO, SaleChannelVO } from '@/types/api'
import { formatMoney, statusText } from '@/utils/format'

type Decision = 'REAUCTION' | 'SECKILL' | 'RETURN_INVENTORY'
const route = useRoute()
const router = useRouter()
const listing = ref<ListingVO | null>(null)
const channels = ref<SaleChannelVO[]>([])
const loading = ref(true)
const loadError = ref('')
const selected = ref<Decision>('SECKILL')
const seckillPrice = ref('')
const submitting = ref(false)

const options = [
  { value: 'REAUCTION' as const, title: '重新开启拍卖', description: '调整排期重新发起竞拍，冲刺更高成交价。', icon: Gavel },
  { value: 'SECKILL' as const, title: '转入 24h 限时秒杀', description: '限时直降特惠，免保证金，下单锁单 15 分钟快速变现。', icon: Zap },
  { value: 'RETURN_INVENTORY' as const, title: '暂时下架', description: '退出当前售卖频道，后续随时可以重新上架。', icon: Archive },
]

const decisionDeadline = computed(() => {
  const auction = channels.value
    .filter((c) => c.channel === 'AUCTION' && c.status === 'UNSOLD' && c.endsAt)
    .sort((a, b) => new Date(b.endsAt).getTime() - new Date(a.endsAt).getTime())[0]
  if (!auction) return null
  return new Date(new Date(auction.endsAt).getTime() + 24 * 60 * 60_000).toISOString()
})

async function load(): Promise<void> {
  loading.value = true
  loadError.value = ''
  try {
    const id = String(route.params.id)
    const [detail, history] = await Promise.all([
      apiRequest<ListingVO>(`/listings/${id}/mine`),
      apiRequest<SaleChannelVO[]>(`/listings/${id}/channels`).catch(() => []),
    ])
    listing.value = detail
    channels.value = history
    seckillPrice.value = detail.seckillPrice || ''
    if (!detail.seckillPrice) selected.value = 'RETURN_INVENTORY'
  } catch (error) {
    loadError.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

async function submit(): Promise<void> {
  if (!listing.value || submitting.value) return
  if (selected.value === 'SECKILL' && !/^\d+(\.\d{1,2})?$/.test(seckillPrice.value)) {
    ElMessage.warning('请输入有效的秒杀价')
    return
  }
  submitting.value = true
  try {
    await apiRequest<void>(`/listings/${listing.value.id}/unsold-decisions`, {
      method: 'POST',
      body: JSON.stringify({
        decision: selected.value,
        seckillPrice: selected.value === 'SECKILL' ? seckillPrice.value : null,
      }),
    })
    ElMessage.success('流拍处置已提交')
    await router.push(selected.value === 'REAUCTION' ? `/workspace/listings/${listing.value.id}` : '/workspace/listings')
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    submitting.value = false
  }
}

onMounted(load)
</script>

<template>
  <div v-if="listing" class="space-y-6">
    <PageHeading eyebrow="UNSOLD DECISION" :title="listing.title" description="未授权自动降级的拍品，流拍后可在 24 小时内自主选择下一步渠道。">
      <template #actions>
        <StatusPill :text="statusText(listing.status)" :tone="listing.status === 'WAITING_SELLER_DECISION' ? 'warning' : 'neutral'" />
      </template>
    </PageHeading>

    <div class="flex flex-wrap items-center justify-between gap-4 rounded-xl border border-amber-200 bg-amber-50/70 px-5 py-4">
      <div class="flex items-center gap-3">
        <TimerReset :size="20" class="text-amber-700" />
        <div>
          <p class="text-xs font-bold text-slate-900">24 小时选择期</p>
          <p class="text-[11px] text-slate-600">超时未选择将自动为您下架物品，保障资产安全。</p>
        </div>
      </div>
      <CountdownText v-if="decisionDeadline" :deadline="decisionDeadline" large />
    </div>

    <div class="grid gap-4 sm:grid-cols-3">
      <button
        v-for="opt in options"
        :key="opt.value"
        type="button"
        class="rounded-xl border p-5 text-left transition-colors"
        :class="selected === opt.value ? 'border-slate-900 bg-slate-900 text-white' : 'border-slate-200 bg-white text-slate-900 hover:border-slate-400'"
        @click="selected = opt.value"
      >
        <component :is="opt.icon" :size="18" />
        <h3 class="mt-3 text-sm font-bold">{{ opt.title }}</h3>
        <p class="mt-1 text-xs" :class="selected === opt.value ? 'text-slate-300' : 'text-slate-500'">{{ opt.description }}</p>
      </button>
    </div>

    <div class="max-w-lg space-y-4 rounded-xl border border-slate-200/80 bg-white p-5">
      <div v-if="selected === 'SECKILL'">
        <label class="mb-1.5 block text-xs font-semibold text-slate-700">确认秒杀价（不高于原起拍价 {{ formatMoney(listing.startPrice) }}）</label>
        <input v-model="seckillPrice" inputmode="decimal" class="w-full rounded-lg border border-slate-300 px-3.5 py-2 font-mono text-sm outline-none focus:border-slate-900" />
      </div>
      <button
        type="button"
        :disabled="submitting || listing.status !== 'WAITING_SELLER_DECISION'"
        class="w-full rounded-lg bg-slate-900 py-2.5 text-xs font-semibold text-white hover:bg-red-600 disabled:opacity-40"
        @click="submit"
      >
        {{ submitting ? '提交中…' : '确认流拍处置' }}
      </button>
    </div>
  </div>
  <EmptyState v-else-if="!loading" title="流拍商品读取失败" :description="loadError || '请确认商品归属。'" />
</template>
