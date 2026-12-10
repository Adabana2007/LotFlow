<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { MessageSquareText, PackageCheck, RotateCcw, ShieldCheck, Truck } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import StatusPill from '@/components/StatusPill.vue'
import CountdownText from '@/components/CountdownText.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, createIdempotencyKey, errorMessage } from '@/api/client'
import { useAuthStore } from '@/stores/auth'
import type { ListingVO, OrderVO, WalletVO } from '@/types/api'
import { formatMoney, sourceText, statusText } from '@/utils/format'

const route = useRoute()
const auth = useAuthStore()
const order = ref<OrderVO | null>(null)
const listing = ref<ListingVO | null>(null)
const wallet = ref<WalletVO | null>(null)
const loading = ref(true)
const acting = ref(false)
const loadError = ref('')
const disputeVisible = ref(false)
const disputeForm = reactive({ reason: '', evidenceSummary: '' })
const shipmentVisible = ref(false)
const shipmentForm = reactive({ carrier: '', trackingNo: '' })

const isPendingPayment = computed(() => ['PENDING_PAYMENT', 'SECOND_CHANCE'].includes(order.value?.status || ''))
const isShipped = computed(() => order.value?.status === 'SHIPPED')
const isBuyer = computed(() => order.value?.buyerId === auth.user?.id)
const isSeller = computed(() => order.value?.sellerId === auth.user?.id)
const canShip = computed(() => isSeller.value && order.value?.status === 'PAID')
const canOfferSecondChance = computed(() =>
  isSeller.value && order.value?.status === 'BUYER_DEFAULTED' && !order.value?.offeredSecondChance,
)
const canOpenDispute = computed(
  () =>
    isBuyer.value &&
    order.value?.status === 'RECEIVED' &&
    Boolean(order.value?.disputeDeadline) &&
    new Date(order.value!.disputeDeadline!).getTime() > Date.now(),
)

async function load(): Promise<void> {
  loading.value = true
  loadError.value = ''
  const id = String(route.params.id)
  try {
    order.value = await apiRequest<OrderVO>(`/orders/${id}`)
    const [listingResult, walletResult] = await Promise.all([
      apiRequest<ListingVO>(`/listings/${order.value.listingId}`).catch(() => null),
      auth.isAuthenticated ? apiRequest<WalletVO>('/wallet').catch(() => null) : Promise.resolve(null),
    ])
    listing.value = listingResult
    wallet.value = walletResult
  } catch (error) {
    order.value = null
    loadError.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

async function pay(): Promise<void> {
  if (!order.value || acting.value) return
  acting.value = true
  try {
    order.value = await apiRequest<OrderVO>(`/orders/${order.value.id}/payments`, {
      method: 'POST',
      headers: { 'Idempotency-Key': createIdempotencyKey('payment') },
    })
    ElMessage.success('钱包支付成功，已进入履约阶段')
  } catch (error) {
    ElMessage.error(errorMessage(error))
    if (String((error as { status?: number }).status) === '409') await load()
  } finally {
    acting.value = false
  }
}

async function confirmReceipt(): Promise<void> {
  if (!order.value || acting.value) return
  acting.value = true
  try {
    order.value = await apiRequest<OrderVO>(`/orders/${order.value.id}/receipt-confirmations`, { method: 'POST' })
    ElMessage.success('已确认收货，货款将在争议观察期结束后结算')
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    acting.value = false
  }
}

async function ship(): Promise<void> {
  if (!order.value || acting.value) return
  if (!shipmentForm.carrier.trim() || !shipmentForm.trackingNo.trim()) {
    ElMessage.warning('请填写物流承运方与运单号')
    return
  }
  acting.value = true
  try {
    order.value = await apiRequest<OrderVO>(`/orders/${order.value.id}/shipments`, {
      method: 'POST',
      body: JSON.stringify(shipmentForm),
    })
    shipmentVisible.value = false
    ElMessage.success('发货信息已录入')
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    acting.value = false
  }
}

async function offerSecondChance(): Promise<void> {
  if (!order.value || acting.value) return
  acting.value = true
  try {
    order.value = await apiRequest<OrderVO>(`/orders/${order.value.id}/second-chance-offers`, { method: 'POST' })
    ElMessage.success('已向第二高出价者发出顺延付款邀请')
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    acting.value = false
  }
}

async function openDispute(): Promise<void> {
  if (!order.value || acting.value) return
  if (!disputeForm.reason.trim()) {
    ElMessage.warning('请填写争议原因')
    return
  }
  acting.value = true
  try {
    order.value = await apiRequest<OrderVO>(`/orders/${order.value.id}/disputes`, {
      method: 'POST',
      body: JSON.stringify(disputeForm),
    })
    disputeVisible.value = false
    ElMessage.success('争议已提交，平台将暂停货款结算')
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    acting.value = false
  }
}

onMounted(load)
</script>

<template>
  <div v-if="order" class="space-y-6">
    <PageHeading
      eyebrow="ORDER DETAIL"
      :title="listing?.title || `订单 #${order.orderNo}`"
      :description="`订单号 ${order.orderNo} · ${sourceText(order.sourceType)}`"
    >
      <template #actions>
        <StatusPill :text="statusText(order.status)" :tone="order.status === 'DISPUTED' ? 'danger' : isPendingPayment ? 'warning' : 'success'" />
        <RouterLink to="/messages" class="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 hover:border-slate-900">
          <MessageSquareText :size="14" /> 交易消息
        </RouterLink>
      </template>
    </PageHeading>

    <div v-if="isPendingPayment && order.paymentDeadline" class="flex flex-wrap items-center justify-between gap-4 rounded-xl bg-slate-900 px-5 py-4 text-white">
      <div>
        <p class="text-xs font-semibold text-amber-300">库存已为你锁定，请在截止前完成虚拟钱包付款</p>
        <p class="mt-0.5 text-[11px] text-slate-300">超时未支付将自动关闭订单并释放库存。</p>
      </div>
      <div class="rounded-lg bg-white px-3 py-1.5">
        <CountdownText :deadline="order.paymentDeadline" large />
      </div>
    </div>

    <div class="grid gap-6 lg:grid-cols-12">
      <div class="space-y-5 lg:col-span-8">
        <section class="rounded-xl border border-slate-200/80 bg-white p-5">
          <h2 class="mb-4 text-sm font-bold text-slate-900">交易详情</h2>
          <dl class="grid gap-3 text-xs sm:grid-cols-2">
            <div class="rounded-lg bg-slate-50 p-3"><dt class="text-slate-400">订单编号</dt><dd class="mt-1 font-mono font-semibold text-slate-900">{{ order.orderNo }}</dd></div>
            <div class="rounded-lg bg-slate-50 p-3"><dt class="text-slate-400">来源渠道</dt><dd class="mt-1 font-semibold text-slate-900">{{ sourceText(order.sourceType) }}</dd></div>
            <div class="rounded-lg bg-slate-50 p-3"><dt class="text-slate-400">成交金额</dt><dd class="mt-1 font-mono font-bold text-slate-900 tabular-nums">{{ formatMoney(order.amount) }}</dd></div>
            <div class="rounded-lg bg-slate-50 p-3"><dt class="text-slate-400">抵扣保证金</dt><dd class="mt-1 font-mono font-semibold text-slate-900 tabular-nums">{{ order.sourceType === 'SECKILL' ? '免保证金' : formatMoney(order.depositApplied) }}</dd></div>
            <div v-if="order.carrier" class="rounded-lg bg-slate-50 p-3 sm:col-span-2">
              <dt class="text-slate-400">物流运单</dt>
              <dd class="mt-1 font-mono font-semibold text-slate-900">{{ order.carrier }} · {{ order.trackingNo }}</dd>
            </div>
          </dl>
        </section>
      </div>

      <aside class="space-y-4 lg:col-span-4">
        <section class="space-y-4 rounded-xl border border-slate-200/80 bg-white p-5">
          <div class="flex items-center justify-between">
            <h3 class="text-sm font-bold text-slate-900">支付与履约操作</h3>
            <StatusPill text="钱包担保" tone="success" />
          </div>
          <div class="rounded-lg bg-slate-50 p-3.5 text-xs">
            <span class="text-slate-500">当前钱包可用余额</span>
            <p class="mt-1 font-mono text-lg font-bold text-slate-900 tabular-nums">
              {{ wallet ? formatMoney(wallet.availableBalance) : '—' }}
            </p>
          </div>

          <button v-if="isBuyer && isPendingPayment" type="button" :disabled="acting" class="w-full rounded-xl bg-red-600 py-2.5 text-xs font-bold text-white hover:bg-red-700 disabled:opacity-50" @click="pay">
            {{ acting ? '支付中…' : `确认使用钱包付款 (${formatMoney(order.amount)})` }}
          </button>
          <button v-else-if="isBuyer && isShipped" type="button" :disabled="acting" class="flex w-full items-center justify-center gap-1.5 rounded-xl bg-slate-900 py-2.5 text-xs font-bold text-white hover:bg-slate-800" @click="confirmReceipt">
            <PackageCheck :size="15" /> 确认收货
          </button>
          <button v-else-if="canShip" type="button" class="flex w-full items-center justify-center gap-1.5 rounded-xl bg-slate-900 py-2.5 text-xs font-bold text-white hover:bg-slate-800" @click="shipmentVisible = true">
            <Truck :size="15" /> 填写发货运单
          </button>
          <button v-else-if="canOfferSecondChance" type="button" :disabled="acting" class="flex w-full items-center justify-center gap-1.5 rounded-xl bg-amber-600 py-2.5 text-xs font-bold text-white hover:bg-amber-700" @click="offerSecondChance">
            <RotateCcw :size="15" /> 顺延第二高出价者
          </button>

          <RouterLink
            v-if="order.disputeStatus"
            :to="`/orders/${order.id}/disputes/${order.id}`"
            class="block w-full rounded-lg border border-slate-300 py-2 text-center text-xs font-semibold text-slate-800 hover:border-slate-900"
          >
            查看争议详情与进度
          </RouterLink>
          <button
            v-else-if="canOpenDispute"
            type="button"
            class="w-full rounded-lg border border-red-200 py-2 text-xs font-semibold text-red-600 hover:bg-red-50"
            @click="disputeVisible = true"
          >
            发起交易争议
          </button>

          <div class="flex items-start gap-2 text-[11px] text-slate-500">
            <ShieldCheck :size="14" class="mt-0.5 shrink-0 text-emerald-600" />
            <span>货款进入平台担保账户，确认收货且争议期结束后自动结算给卖家。</span>
          </div>
        </section>
      </aside>
    </div>

    <ElDialog v-model="disputeVisible" title="发起交易争议" width="480px">
      <div class="space-y-3">
        <div>
          <label class="mb-1 block text-xs font-semibold text-slate-700">争议原因</label>
          <input v-model="disputeForm.reason" maxlength="2000" placeholder="例如：实物成色与披露严重不符" class="w-full rounded-lg border border-slate-200 px-3 py-2 text-sm" />
        </div>
        <div>
          <label class="mb-1 block text-xs font-semibold text-slate-700">证据说明</label>
          <textarea v-model="disputeForm.evidenceSummary" rows="4" maxlength="3000" placeholder="说明沟通记录、物流签收或瑕疵对比依据" class="w-full rounded-lg border border-slate-200 px-3 py-2 text-sm" />
        </div>
      </div>
      <template #footer>
        <div class="flex justify-end gap-2">
          <button type="button" class="rounded-lg border border-slate-200 px-4 py-2 text-xs" @click="disputeVisible = false">取消</button>
          <button type="button" :disabled="acting" class="rounded-lg bg-red-600 px-4 py-2 text-xs font-semibold text-white" @click="openDispute">提交人工处理</button>
        </div>
      </template>
    </ElDialog>

    <ElDialog v-model="shipmentVisible" title="填写发货信息" width="440px">
      <div class="space-y-3">
        <div>
          <label class="mb-1 block text-xs font-semibold text-slate-700">物流承运方</label>
          <input v-model="shipmentForm.carrier" maxlength="80" placeholder="例如：顺丰速运" class="w-full rounded-lg border border-slate-200 px-3 py-2 text-sm" />
        </div>
        <div>
          <label class="mb-1 block text-xs font-semibold text-slate-700">运单号</label>
          <input v-model="shipmentForm.trackingNo" maxlength="120" placeholder="填写真实运单号" class="w-full rounded-lg border border-slate-200 px-3 py-2 font-mono text-sm" />
        </div>
      </div>
      <template #footer>
        <div class="flex justify-end gap-2">
          <button type="button" class="rounded-lg border border-slate-200 px-4 py-2 text-xs" @click="shipmentVisible = false">取消</button>
          <button type="button" :disabled="acting" class="rounded-lg bg-slate-900 px-4 py-2 text-xs font-semibold text-white" @click="ship">确认发货</button>
        </div>
      </template>
    </ElDialog>
  </div>
  <EmptyState v-else-if="!loading" title="订单不存在或无权查看" :description="loadError || '请确认订单归属。'" />
</template>
