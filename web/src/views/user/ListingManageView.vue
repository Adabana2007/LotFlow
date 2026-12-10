<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Bot, CalendarClock, ImagePlus, Send, Sparkles, TriangleAlert } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import StatusPill from '@/components/StatusPill.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type { AiTaskVO, ListingVO, SaleChannelVO, SellerListingImageVO } from '@/types/api'
import { categoryText, channelText, conditionText, formatFullDate, formatMoney, statusText } from '@/utils/format'
import {
  createSchedulePickerGuard,
  defaultScheduledStart,
  normalizeScheduleDate,
  validateScheduledStart,
} from '@/utils/schedule'
import { uploadListingImage } from '@/utils/upload'

const route = useRoute()
const router = useRouter()
const listing = ref<ListingVO | null>(null)
const channels = ref<SaleChannelVO[]>([])
const images = ref<SellerListingImageVO[]>([])
const loading = ref(true)
const saving = ref(false)
const uploading = ref(false)
const submitting = ref(false)
const scheduling = ref(false)
const analyzing = ref(false)
const loadError = ref('')
const analysisError = ref('')
const analysisTask = ref<AiTaskVO | null>(null)
const analysisHistory = ref<AiTaskVO[]>([])
const fileInput = ref<HTMLInputElement | null>(null)
const scheduleTime = ref<Date | null>(defaultScheduledStart())

interface ParsedSellerAnalysis {
  summary: string
  recommendations: string[]
  suggestedSeckillPrice?: string | null
  suggestedShopPrice?: string | null
}

/** 清理分析报告中偶发的英文状态枚举或字段括号注释，保持面向普通用户的中文阅读体验。 */
function cleanAnalysisCopy(text: string): string {
  return text
    .replace(/[（(]\s*(?:[A-Z][A-Z0-9_]{2,}|[a-zA-Z][a-zA-Z0-9_]*\s*=\s*[^）)]+)\s*[）)]/g, '')
    .replace(/\s{2,}/g, ' ')
    .trim()
}

function parseAnalysis(raw?: string | null): ParsedSellerAnalysis | null {
  if (!raw || !raw.trim()) return null
  try {
    const obj = JSON.parse(raw) as Partial<ParsedSellerAnalysis>
    if (typeof obj.summary === 'string' && obj.summary.trim()) {
      return {
        summary: cleanAnalysisCopy(obj.summary),
        recommendations: Array.isArray(obj.recommendations)
          ? obj.recommendations
              .filter((x): x is string => typeof x === 'string' && x.trim().length > 0)
              .map(cleanAnalysisCopy)
          : [],
        suggestedSeckillPrice: obj.suggestedSeckillPrice ?? null,
        suggestedShopPrice: obj.suggestedShopPrice ?? null,
      }
    }
  } catch {
    // 非 JSON 历史文本直接按摘要展示
  }
  return { summary: cleanAnalysisCopy(raw), recommendations: [] }
}

const parsedAnalysis = computed(() => parseAnalysis(analysisTask.value?.outputSummary))

const form = reactive({
  title: '',
  description: '',
  categoryCode: 'PHONE_PC',
  conditionCode: 'GOOD',
  defects: '',
  startPrice: '',
  seckillPrice: '',
  shopPrice: '',
  durationHours: 24,
  scheduledStart: defaultScheduledStart() as Date | null,
  autoDowngrade: true,
  chatEnabled: true,
})

const draftSchedulePicker = createSchedulePickerGuard(() => form.scheduledStart)
const activateSchedulePicker = createSchedulePickerGuard(() => scheduleTime.value)

const editable = computed(() => Boolean(listing.value && ['DRAFT', 'CHANGES_REQUIRED'].includes(listing.value.status)))
const canSchedule = computed(() => listing.value?.status === 'APPROVED')

function populate(detail: ListingVO): void {
  form.title = detail.title
  form.description = detail.description
  form.categoryCode = detail.categoryCode
  form.conditionCode = detail.conditionCode
  form.defects = detail.defects || ''
  form.startPrice = detail.startPrice
  form.seckillPrice = detail.seckillPrice || ''
  form.shopPrice = detail.shopPrice || ''
  form.durationHours = detail.durationHours
  const parsedDate = normalizeScheduleDate(detail.scheduledStart)
  form.scheduledStart = parsedDate && !validateScheduledStart(parsedDate) ? parsedDate : defaultScheduledStart()
  scheduleTime.value = form.scheduledStart
  form.autoDowngrade = detail.autoDowngrade
}

async function load(): Promise<void> {
  loading.value = true
  loadError.value = ''
  try {
    const id = String(route.params.id)
    const [detail, history, imageRows, analysisRows] = await Promise.all([
      apiRequest<ListingVO>(`/listings/${id}/mine`),
      apiRequest<SaleChannelVO[]>(`/listings/${id}/channels`).catch(() => []),
      apiRequest<SellerListingImageVO[]>(`/listings/${id}/images`).catch(() => []),
      apiRequest<AiTaskVO[]>(`/ai/seller-analyses?listingId=${id}&limit=5`).catch(() => []),
    ])
    listing.value = detail
    channels.value = history
    images.value = imageRows
    analysisHistory.value = analysisRows
    analysisTask.value = analysisRows[0] || null
    if (analysisTask.value && ['QUEUED', 'RUNNING'].includes(analysisTask.value.status)) {
      void pollAnalysisTask(analysisTask.value.id)
    } else if (analysisTask.value && ['FAILED', 'FALLBACK'].includes(analysisTask.value.status)) {
      analysisError.value = analysisTask.value.errorCode
        ? `上次分析未完成（${analysisTask.value.errorCode}），可重新生成`
        : '上次分析暂不可用，可点击重新生成'
    }
    populate(detail)
  } catch (error) {
    listing.value = null
    loadError.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

async function save(): Promise<void> {
  if (!listing.value || !editable.value || saving.value) return
  const scheduleError = validateScheduledStart(form.scheduledStart)
  if (scheduleError) {
    ElMessage.warning(scheduleError)
    return
  }
  saving.value = true
  try {
    await apiRequest<void>(`/listings/${listing.value.id}`, {
      method: 'PUT',
      headers: { 'If-Match': String(listing.value.version) },
      body: JSON.stringify({
        title: form.title.trim(),
        description: form.description.trim(),
        categoryCode: form.categoryCode,
        conditionCode: form.conditionCode,
        defects: form.defects.trim(),
        startPrice: form.startPrice,
        durationHours: form.durationHours,
        scheduledStart: normalizeScheduleDate(form.scheduledStart)?.toISOString(),
        autoDowngrade: form.autoDowngrade,
        seckillPrice: form.autoDowngrade ? form.seckillPrice : null,
        shopPrice: form.autoDowngrade ? form.shopPrice : null,
        chatEnabled: form.chatEnabled,
      }),
    })
    ElMessage.success('拍品信息已更新')
    await load()
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    saving.value = false
  }
}

async function handleFiles(event: Event): Promise<void> {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files || [])
  input.value = ''
  if (!files.length || !listing.value || uploading.value) return
  uploading.value = true
  try {
    for (const [index, file] of files.entries()) {
      await uploadListingImage(listing.value.id, file, images.value.length + index)
    }
    ElMessage.success('图片已上传')
    await load()
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    uploading.value = false
  }
}

async function submitReview(): Promise<void> {
  if (!listing.value || submitting.value) return
  if (!images.value.length) {
    ElMessage.warning('请先上传至少一张商品图片')
    return
  }
  submitting.value = true
  try {
    const res = await apiRequest<{ reviewTaskId: string }>(`/listings/${listing.value.id}/submissions`, { method: 'POST' })
    ElMessage.success(`已提交审核，任务 #${res.reviewTaskId}`)
    await load()
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    submitting.value = false
  }
}

async function scheduleAuction(): Promise<void> {
  if (!listing.value || scheduling.value) return
  const scheduleError = validateScheduledStart(scheduleTime.value)
  if (scheduleError) {
    ElMessage.warning(scheduleError)
    return
  }
  const scheduled = normalizeScheduleDate(scheduleTime.value)!
  scheduling.value = true
  try {
    const res = await apiRequest<{ auctionId: string }>(`/listings/${listing.value.id}/auction-schedules`, {
      method: 'POST',
      body: JSON.stringify({ scheduledStart: scheduled.toISOString() }),
    })
    ElMessage.success(`拍卖已排期，场次 #${res.auctionId}`)
    await router.push('/workspace/listings')
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    scheduling.value = false
  }
}

async function pollAnalysisTask(taskId: string): Promise<void> {
  analyzing.value = true
  analysisError.value = ''
  try {
    let finished = false
    for (let i = 0; i < 30; i += 1) {
      await new Promise((resolve) => window.setTimeout(resolve, 1500))
      const latest = await apiRequest<AiTaskVO>(`/ai/tasks/${taskId}`)
      analysisTask.value = latest
      if (['SUCCEEDED', 'FAILED', 'FALLBACK'].includes(latest.status)) {
        finished = true
        break
      }
    }
    if (!finished) {
      analysisError.value = '分析仍在后台生成中，可稍后刷新页面查看持久化结果。'
      return
    }
    if (analysisTask.value?.status === 'SUCCEEDED') {
      if (listing.value) {
        analysisHistory.value = await apiRequest<AiTaskVO[]>(
          `/ai/seller-analyses?listingId=${listing.value.id}&limit=5`,
        ).catch(() => (analysisTask.value ? [analysisTask.value] : []))
      }
      ElMessage.success('经营建议已生成并自动保存')
    } else if (analysisTask.value && ['FAILED', 'FALLBACK'].includes(analysisTask.value.status)) {
      analysisError.value = analysisTask.value.errorCode
        ? `经营分析暂时不可用（${analysisTask.value.errorCode}），请稍后重试。`
        : '经营分析暂时不可用，请稍后重试。'
    }
  } catch (error) {
    analysisError.value = errorMessage(error)
  } finally {
    analyzing.value = false
  }
}

async function analyze(): Promise<void> {
  if (!listing.value || analyzing.value) return
  analyzing.value = true
  analysisError.value = ''
  try {
    const submitted = await apiRequest<{ taskId: string }>('/ai/seller-analyses', {
      method: 'POST',
      body: JSON.stringify({ listingId: listing.value.id }),
    })
    ElMessage.info('已开始生成经营建议，通常需要 5~15 秒…')
    await pollAnalysisTask(submitted.taskId)
  } catch (error) {
    analysisError.value = errorMessage(error)
    analyzing.value = false
  }
}

onMounted(load)
</script>

<template>
  <div v-if="listing" class="space-y-6">
    <PageHeading
      eyebrow="LISTING MANAGE"
      :title="listing.title"
      :description="`#${listing.id} · ${categoryText(listing.categoryCode)} · ${conditionText(listing.conditionCode)} · 版本 v${listing.version}`"
    >
      <template #actions>
        <StatusPill :text="statusText(listing.status)" :tone="listing.status === 'REJECTED' ? 'danger' : editable ? 'warning' : 'success'" />
        <RouterLink to="/workspace/listings" class="rounded-lg border border-slate-200 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 hover:border-slate-900">返回列表</RouterLink>
      </template>
    </PageHeading>

    <div v-if="listing.rejectionReason" class="flex items-start gap-2 rounded-xl border border-red-200 bg-red-50 p-4 text-xs text-red-800">
      <TriangleAlert :size="16" class="mt-0.5 shrink-0" />
      <div><strong>审核意见：</strong>{{ listing.rejectionReason }}</div>
    </div>

    <div class="grid gap-6 xl:grid-cols-12">
      <section class="space-y-4 rounded-xl border border-slate-200/80 bg-white p-5 xl:col-span-8">
        <div class="flex items-center justify-between border-b border-slate-100 pb-3">
          <h2 class="text-sm font-bold text-slate-900">基础信息（版本 v{{ listing.version }}）</h2>
          <StatusPill :text="editable ? '可编辑' : '只读'" :tone="editable ? 'success' : 'neutral'" />
        </div>
        <div>
          <label class="mb-1 block text-xs font-semibold text-slate-700">标题</label>
          <input v-model="form.title" :disabled="!editable" class="w-full rounded-lg border border-slate-200 px-3 py-2 text-sm disabled:bg-slate-50" />
        </div>
        <div>
          <label class="mb-1 block text-xs font-semibold text-slate-700">描述</label>
          <textarea v-model="form.description" rows="4" :disabled="!editable" class="w-full rounded-lg border border-slate-200 px-3 py-2 text-sm disabled:bg-slate-50" />
        </div>
        <div>
          <label class="mb-1 block text-xs font-semibold text-slate-700">已知瑕疵</label>
          <textarea v-model="form.defects" rows="2" :disabled="!editable" class="w-full rounded-lg border border-slate-200 px-3 py-2 text-sm disabled:bg-slate-50" />
        </div>
        <div class="grid gap-3 sm:grid-cols-3">
          <div>
            <label class="mb-1 block text-xs font-semibold text-slate-700">起拍价</label>
            <input v-model="form.startPrice" :disabled="!editable" class="w-full rounded-lg border border-slate-200 px-3 py-2 font-mono text-sm disabled:bg-slate-50" />
          </div>
          <div>
            <label class="mb-1 block text-xs font-semibold text-slate-700">秒杀价</label>
            <input v-model="form.seckillPrice" :disabled="!editable || !form.autoDowngrade" class="w-full rounded-lg border border-slate-200 px-3 py-2 font-mono text-sm disabled:bg-slate-50" />
          </div>
          <div>
            <label class="mb-1 block text-xs font-semibold text-slate-700">商城价</label>
            <input v-model="form.shopPrice" :disabled="!editable || !form.autoDowngrade" class="w-full rounded-lg border border-slate-200 px-3 py-2 font-mono text-sm disabled:bg-slate-50" />
          </div>
        </div>
        <div v-if="editable">
          <label class="mb-1 block text-xs font-semibold text-slate-700">计划开拍时间</label>
          <el-date-picker
            v-model="form.scheduledStart"
            type="datetime"
            format="YYYY-MM-DD HH:mm"
            placeholder="选择开拍日期与时间"
            :clearable="false"
            :editable="false"
            :show-now="false"
            :disabled-date="draftSchedulePicker.disabledDate"
            :disabled-hours="draftSchedulePicker.disabledHours"
            :disabled-minutes="draftSchedulePicker.disabledMinutes"
            class="!w-full"
          />
          <p class="mt-1 text-[11px] text-slate-400">最早可选当前时间 30 分钟后，最晚支持提前 7 天开拍</p>
        </div>
        <button v-if="editable" type="button" :disabled="saving" class="rounded-lg bg-slate-900 px-4 py-2 text-xs font-semibold text-white hover:bg-slate-800 disabled:opacity-50" @click="save">
          {{ saving ? '保存中…' : '保存变更' }}
        </button>

        <!-- 商品图片 -->
        <div class="border-t border-slate-100 pt-4">
          <div class="mb-3 flex items-center justify-between">
            <span class="text-xs font-semibold text-slate-700">已上传图片 ({{ images.length }})</span>
            <button v-if="editable" type="button" :disabled="uploading" class="inline-flex items-center gap-1 rounded-lg border border-slate-200 px-3 py-1.5 text-xs text-slate-700 hover:border-slate-900" @click="fileInput?.click()">
              <ImagePlus :size="13" /> {{ uploading ? '上传中…' : '添加图片' }}
            </button>
            <input ref="fileInput" class="hidden" type="file" accept="image/jpeg,image/png,image/webp" multiple @change="handleFiles" />
          </div>
          <div v-if="images.length" class="grid grid-cols-3 gap-3 sm:grid-cols-5">
            <div v-for="img in images" :key="img.id" class="h-24 overflow-hidden rounded-lg border border-slate-200">
              <img :src="img.url" :alt="`图片 ${img.sortOrder + 1}`" class="h-full w-full object-cover" />
            </div>
          </div>
          <p v-else class="text-xs text-slate-400">尚未上传商品图片。</p>
        </div>
      </section>

      <aside class="space-y-4 xl:col-span-4">
        <section class="space-y-3 rounded-xl border border-slate-200/80 bg-white p-5">
          <h3 class="text-sm font-bold text-slate-900">下一步操作</h3>
          <button
            v-if="editable"
            type="button"
            :disabled="submitting || !images.length"
            class="flex w-full items-center justify-center gap-1.5 rounded-lg bg-red-600 py-2.5 text-xs font-semibold text-white hover:bg-red-700 disabled:opacity-40"
            @click="submitReview"
          >
            <Send :size="14" /> {{ submitting ? '提交中…' : '提交平台审核' }}
          </button>
          <p v-if="editable" class="text-[11px] leading-relaxed text-slate-400">
            老卖家低风险商品通过后将按计划时间自动排期上架；新卖家前 3 件由平台人工复核。
          </p>
          <template v-if="canSchedule">
            <p class="text-xs text-slate-500">审核已通过，确认开拍时间后自动冻结卖家保证金并创建场次（最早可选 30 分钟后）。</p>
            <el-date-picker
              v-model="scheduleTime"
              type="datetime"
              format="YYYY-MM-DD HH:mm"
              placeholder="选择开拍日期与时间"
              :clearable="false"
              :editable="false"
              :show-now="false"
              :disabled-date="activateSchedulePicker.disabledDate"
              :disabled-hours="activateSchedulePicker.disabledHours"
              :disabled-minutes="activateSchedulePicker.disabledMinutes"
              class="!w-full"
            />
            <button type="button" :disabled="scheduling" class="flex w-full items-center justify-center gap-1.5 rounded-lg bg-slate-900 py-2.5 text-xs font-semibold text-white hover:bg-slate-800" @click="scheduleAuction">
              <CalendarClock :size="14" /> {{ scheduling ? '排期中…' : '确认拍卖排期' }}
            </button>
          </template>
          <RouterLink
            v-if="listing.status === 'WAITING_SELLER_DECISION'"
            :to="`/workspace/listings/${listing.id}/unsold`"
            class="flex w-full items-center justify-center rounded-lg bg-amber-600 py-2.5 text-xs font-semibold text-white hover:bg-amber-700"
          >
            前往流拍处置
          </RouterLink>
        </section>

        <section class="space-y-3 rounded-xl border border-slate-200/80 bg-white p-5">
          <div class="flex items-center justify-between">
            <span class="inline-flex items-center gap-1.5 text-sm font-bold text-slate-900"><Bot :size="15" /> AI 售价与经营建议</span>
            <StatusPill text="AI 建议" tone="success" />
          </div>
          <p class="text-xs text-slate-500">结合成色与出价表现，为你整理定价和转售建议。</p>
          <button type="button" :disabled="analyzing" class="flex w-full items-center justify-center gap-1.5 rounded-lg border border-slate-300 py-2 text-xs font-semibold text-slate-800 hover:border-slate-900 disabled:opacity-50" @click="analyze">
            <Sparkles :size="14" /> {{ analyzing ? 'AI 分析生成中…' : analysisTask ? '重新生成经营建议' : '生成经营建议' }}
          </button>

          <div v-if="parsedAnalysis" class="space-y-2.5 rounded-lg border border-slate-200/80 bg-slate-50 p-3.5 text-xs leading-relaxed text-slate-700">
            <div class="flex items-center justify-between text-[11px] text-slate-400">
              <span>已保存分析报告</span>
              <span v-if="analysisTask?.createdAt" class="font-mono">{{ formatFullDate(analysisTask.createdAt) }}</span>
            </div>
            <p class="font-medium text-slate-900">{{ parsedAnalysis.summary }}</p>
            <ul v-if="parsedAnalysis.recommendations.length" class="list-disc space-y-1 pl-4 text-slate-600">
              <li v-for="(tip, idx) in parsedAnalysis.recommendations" :key="idx">{{ tip }}</li>
            </ul>
            <div v-if="parsedAnalysis.suggestedSeckillPrice || parsedAnalysis.suggestedShopPrice" class="grid grid-cols-2 gap-2 border-t border-slate-200/70 pt-2">
              <div v-if="parsedAnalysis.suggestedSeckillPrice" class="rounded bg-white px-2.5 py-1.5">
                <span class="block text-[10px] text-slate-400">建议秒杀价</span>
                <strong class="font-mono text-xs text-slate-900">{{ parsedAnalysis.suggestedSeckillPrice }}</strong>
              </div>
              <div v-if="parsedAnalysis.suggestedShopPrice" class="rounded bg-white px-2.5 py-1.5">
                <span class="block text-[10px] text-slate-400">建议商城价</span>
                <strong class="font-mono text-xs text-slate-900">{{ parsedAnalysis.suggestedShopPrice }}</strong>
              </div>
            </div>
          </div>
          <div v-else-if="analyzing" class="rounded-lg bg-slate-50 p-3 text-xs text-slate-500">
            正在结合商品成色、出价与流转记录整理建议…
          </div>

          <div v-if="analysisHistory.length > 1" class="flex flex-wrap items-center gap-1.5 pt-1 text-[11px]">
            <span class="text-slate-400">历史版本：</span>
            <button
              v-for="(item, idx) in analysisHistory"
              :key="item.id"
              type="button"
              class="rounded border px-2 py-0.5 font-mono transition-colors"
              :class="analysisTask?.id === item.id ? 'border-slate-900 bg-slate-900 text-white' : 'border-slate-200 bg-white text-slate-600 hover:border-slate-400'"
              @click="analysisTask = item; analysisError = ''"
            >
              #{{ analysisHistory.length - idx }}
            </button>
          </div>
          <p v-if="analysisError" class="text-xs text-red-600">{{ analysisError }}</p>
        </section>

        <section class="space-y-2 rounded-xl border border-slate-200/80 bg-white p-5">
          <h3 class="text-sm font-bold text-slate-900">售卖渠道记录</h3>
          <div v-if="channels.length" class="space-y-2">
            <div v-for="ch in channels" :key="ch.id" class="flex items-center justify-between rounded-lg bg-slate-50 px-3 py-2 text-xs">
              <span class="font-semibold text-slate-800">{{ channelText(ch.channel) }} · {{ statusText(ch.status) }}</span>
              <span class="font-mono text-slate-600">{{ formatMoney(ch.price) }}</span>
            </div>
          </div>
          <p v-else class="text-xs text-slate-400">暂无渠道记录（审核并排期后生成）。</p>
        </section>
      </aside>
    </div>
  </div>
  <EmptyState v-else-if="!loading" title="拍品不存在或无权限" :description="loadError || '请确认商品归属。'" />
</template>
