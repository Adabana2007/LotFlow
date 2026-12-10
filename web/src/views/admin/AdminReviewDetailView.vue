<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Bot } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import StatusPill from '@/components/StatusPill.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type { CursorPage, ListingVO, ReviewTaskVO, SellerListingImageVO } from '@/types/api'
import { categoryText, conditionText, formatDateTime, formatMoney, statusText } from '@/utils/format'

const route = useRoute()
const router = useRouter()
const task = ref<ReviewTaskVO | null>(null)
const listing = ref<ListingVO | null>(null)
const images = ref<SellerListingImageVO[]>([])
const loading = ref(true)
const loadError = ref('')
const decision = ref<'APPROVED' | 'REJECTED' | 'CHANGES_REQUIRED'>('APPROVED')
const reason = ref('')
const submitting = ref(false)

async function load(): Promise<void> {
  loading.value = true
  loadError.value = ''
  try {
    const page = await apiRequest<CursorPage<ReviewTaskVO>>('/admin/review-tasks?limit=100')
    const found = page.items.find((item) => item.id === String(route.params.taskId)) || null
    task.value = found
    if (!found) {
      loadError.value = '审核任务不存在或已离开队列。'
      return
    }
    const [detail, imgRows] = await Promise.all([
      apiRequest<ListingVO>(`/admin/listings/${found.listingId}`).catch(() => null),
      apiRequest<SellerListingImageVO[]>(`/admin/listings/${found.listingId}/images`).catch(() => []),
    ])
    listing.value = detail
    images.value = imgRows
  } catch (error) {
    loadError.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

async function submitDecision(): Promise<void> {
  if (!task.value || submitting.value) return
  if (!reason.value.trim()) {
    ElMessage.warning('请填写人工审核理由')
    return
  }
  submitting.value = true
  try {
    await apiRequest<void>(`/admin/review-tasks/${task.value.id}/decisions`, {
      method: 'POST',
      body: JSON.stringify({ decision: decision.value, reason: reason.value.trim() }),
    })
    ElMessage.success('审核决定已提交并写入审计日志')
    await router.push('/admin/reviews')
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    submitting.value = false
  }
}

onMounted(load)
</script>

<template>
  <div v-if="task" class="space-y-6">
    <PageHeading eyebrow="REVIEW DETAIL" :title="`审核任务 R-${task.id}`" :description="`创建于 ${formatDateTime(task.createdAt)} · 商品 #${task.listingId}`">
      <template #actions>
        <StatusPill :text="statusText(task.riskLevel)" :tone="task.riskLevel === 'HIGH' ? 'danger' : task.riskLevel === 'MEDIUM' ? 'warning' : 'success'" />
        <RouterLink to="/admin/reviews" class="rounded-lg border border-slate-200 bg-white px-3 py-1.5 text-xs font-medium text-slate-700">返回队列</RouterLink>
      </template>
    </PageHeading>

    <div class="grid gap-6 lg:grid-cols-12">
      <div class="space-y-5 lg:col-span-8">
        <section v-if="listing" class="space-y-4 rounded-xl border border-slate-200/80 bg-white p-5 text-xs">
          <div class="flex items-center gap-2">
            <StatusPill :text="categoryText(listing.categoryCode)" />
            <StatusPill :text="conditionText(listing.conditionCode)" />
          </div>
          <h2 class="text-lg font-bold text-slate-900">{{ listing.title }}</h2>
          <div v-if="images.length" class="grid grid-cols-2 gap-3 sm:grid-cols-3">
            <div v-for="img in images" :key="img.id" class="aspect-[4/3] overflow-hidden rounded-lg border border-slate-200 bg-slate-100">
              <img :src="img.url" :alt="`待审商品图 ${img.sortOrder + 1}`" class="h-full w-full object-cover" />
            </div>
          </div>
          <p class="whitespace-pre-wrap leading-relaxed text-slate-600">{{ listing.description }}</p>
          <dl class="grid gap-3 border-t border-slate-100 pt-3 sm:grid-cols-2">
            <div class="rounded-lg bg-slate-50 p-3"><dt class="text-slate-400">已披露瑕疵</dt><dd class="mt-1 text-slate-800">{{ listing.defects || '无' }}</dd></div>
            <div class="rounded-lg bg-slate-50 p-3"><dt class="text-slate-400">三渠道定价</dt><dd class="mt-1 font-mono font-semibold text-slate-900">{{ formatMoney(listing.shopPrice) }} ≤ {{ formatMoney(listing.seckillPrice) }} ≤ {{ formatMoney(listing.startPrice) }}</dd></div>
          </dl>
        </section>

        <section class="rounded-xl border border-slate-200/80 bg-white p-5 text-xs">
          <h3 class="mb-2 flex items-center gap-1.5 text-sm font-bold text-slate-900"><Bot :size="15" /> AI 风险证据摘要</h3>
          <p class="rounded-lg bg-slate-50 p-3.5 leading-relaxed text-slate-700">{{ task.evidenceSummary || '无 AI 风险摘要，请人工核验。' }}</p>
        </section>
      </div>

      <aside class="lg:col-span-4">
        <section class="space-y-4 rounded-xl border border-slate-200/80 bg-white p-5 text-xs">
          <h3 class="text-sm font-bold text-slate-900">人工最终决定</h3>
          <div class="space-y-2">
            <label
              v-for="item in [
                { value: 'APPROVED' as const, label: '审核通过（允许排期开拍）' },
                { value: 'CHANGES_REQUIRED' as const, label: '退回修改（补充信息或价格）' },
                { value: 'REJECTED' as const, label: '驳回上架（违禁或高风险）' },
              ]"
              :key="item.value"
              class="flex cursor-pointer items-center gap-2 rounded-lg border p-3"
              :class="decision === item.value ? 'border-slate-900 bg-slate-50 font-semibold' : 'border-slate-200'"
            >
              <input v-model="decision" type="radio" :value="item.value" />
              <span>{{ item.label }}</span>
            </label>
          </div>
          <div>
            <label class="mb-1 block font-semibold text-slate-700">审核理由（写入审计日志）</label>
            <textarea v-model="reason" rows="4" maxlength="2000" placeholder="说明人工核验结论" class="w-full rounded-lg border border-slate-200 p-3 text-xs outline-none focus:border-slate-900" />
          </div>
          <button type="button" :disabled="submitting" class="w-full rounded-lg bg-slate-900 py-2.5 text-xs font-semibold text-white hover:bg-slate-800 disabled:opacity-40" @click="submitDecision">
            {{ submitting ? '提交中…' : '提交人工决定' }}
          </button>
        </section>
      </aside>
    </div>
  </div>
  <EmptyState v-else-if="!loading" title="审核任务无法读取" :description="loadError || '任务不存在。'" />
</template>
