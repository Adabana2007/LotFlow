<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Bot, Check, ImagePlus, Sparkles, Trash2, WandSparkles } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import StatusPill from '@/components/StatusPill.vue'
import { apiRequest, apiRequestWithMeta, errorMessage } from '@/api/client'
import { useAuthStore } from '@/stores/auth'
import type { AiTaskVO } from '@/types/api'
import { ALL_CATEGORIES, categoryText, conditionText, formatMoneyShort, statusText } from '@/utils/format'
import {
  createSchedulePickerGuard,
  defaultScheduledStart,
  normalizeScheduleDate,
  validateScheduledStart,
} from '@/utils/schedule'
import { uploadListingImage, validateImage } from '@/utils/upload'

interface SelectedImage {
  file: File
  previewUrl: string
  uploaded: boolean
}

const router = useRouter()
const auth = useAuthStore()
const saving = ref(false)
const generating = ref(false)
const uploading = ref(false)
const draftId = ref<string | null>(null)
const aiTask = ref<AiTaskVO | null>(null)
const aiError = ref('')
const uploadError = ref('')
const fileInput = ref<HTMLInputElement | null>(null)
const selectedImages = ref<SelectedImage[]>([])

interface ParsedListingDraft {
  title: string
  description: string
  categoryCode: string | null
  conditionCode: string | null
  defects: string | null
  suggestedStartPrice: string | null
  suggestedSeckillPrice: string | null
  suggestedShopPrice: string | null
  missingInformation: string[]
}

const validCategoryCodes = new Set(ALL_CATEGORIES.map((c) => c.code))
const validConditionCodes = new Set(['NEW', 'LIKE_NEW', 'GOOD', 'FAIR', 'POOR', 'FOR_PARTS'])

const parsedDraft = computed<ParsedListingDraft | null>(() => {
  const raw = aiTask.value?.outputSummary?.trim()
  if (!raw) return null
  try {
    const obj = JSON.parse(raw) as Partial<ParsedListingDraft>
    if (typeof obj.title === 'string' || typeof obj.description === 'string') {
      const cat = typeof obj.categoryCode === 'string' && validCategoryCodes.has(obj.categoryCode) ? obj.categoryCode : null
      const cond = typeof obj.conditionCode === 'string' && validConditionCodes.has(obj.conditionCode) ? obj.conditionCode : null
      return {
        title: (obj.title || '').trim(),
        description: (obj.description || '').trim(),
        categoryCode: cat,
        conditionCode: cond,
        defects: typeof obj.defects === 'string' && obj.defects.trim() ? obj.defects.trim() : null,
        suggestedStartPrice: typeof obj.suggestedStartPrice === 'string' && obj.suggestedStartPrice.trim() ? obj.suggestedStartPrice.trim() : null,
        suggestedSeckillPrice: typeof obj.suggestedSeckillPrice === 'string' && obj.suggestedSeckillPrice.trim() ? obj.suggestedSeckillPrice.trim() : null,
        suggestedShopPrice: typeof obj.suggestedShopPrice === 'string' && obj.suggestedShopPrice.trim() ? obj.suggestedShopPrice.trim() : null,
        missingInformation: Array.isArray(obj.missingInformation)
          ? obj.missingInformation.filter((item): item is string => typeof item === 'string' && item.trim().length > 0).slice(0, 4)
          : [],
      }
    }
  } catch {
    // 非 JSON 文本直接作为描述建议展示
  }
  return {
    title: '',
    description: raw,
    categoryCode: null,
    conditionCode: null,
    defects: null,
    suggestedStartPrice: null,
    suggestedSeckillPrice: null,
    suggestedShopPrice: null,
    missingInformation: [],
  }
})

function applyDraftToForm(): void {
  const draft = parsedDraft.value
  if (!draft) return
  if (draft.title) form.title = draft.title
  if (draft.description) form.description = draft.description
  if (draft.categoryCode) form.categoryCode = draft.categoryCode
  if (draft.conditionCode) form.conditionCode = draft.conditionCode
  if (draft.defects && !form.defects.trim()) form.defects = draft.defects
  if (draft.suggestedStartPrice && !form.startPrice.trim()) form.startPrice = draft.suggestedStartPrice
  if (draft.suggestedSeckillPrice && !form.seckillPrice.trim()) form.seckillPrice = draft.suggestedSeckillPrice
  if (draft.suggestedShopPrice && !form.shopPrice.trim()) form.shopPrice = draft.suggestedShopPrice
  ElMessage.success('已填入左侧表单，请按需微调后发布')
}

const categories = ALL_CATEGORIES

const conditions = [
  ['NEW', '全新'],
  ['LIKE_NEW', '几乎全新'],
  ['GOOD', '成色良好'],
  ['FAIR', '有使用痕迹'],
  ['POOR', '明显瑕疵'],
  ['FOR_PARTS', '仅作配件'],
] as const

const form = reactive({
  title: '',
  categoryCode: 'PHONE_PC',
  conditionCode: 'LIKE_NEW',
  description: '',
  defects: '',
  startPrice: '',
  seckillPrice: '',
  shopPrice: '',
  durationHours: 72,
  scheduledStart: defaultScheduledStart() as Date | null,
  autoDowngrade: true,
  chatEnabled: true,
  sellerDescription: '',
})

const schedulePicker = createSchedulePickerGuard(() => form.scheduledStart)

const priceSummary = computed(() => `${form.shopPrice || '—'} ≤ ${form.seckillPrice || '—'} ≤ ${form.startPrice || '—'}`)

function asCents(value: string): bigint | null {
  if (!/^\d+(\.\d{1,2})?$/.test(value)) return null
  const [whole = '0', fraction = ''] = value.split('.')
  return BigInt(whole) * 100n + BigInt((fraction + '00').slice(0, 2))
}

const priceValid = computed(() => {
  const start = asCents(form.startPrice)
  if (start === null || start <= 0n) return false
  if (!form.autoDowngrade && !form.seckillPrice && !form.shopPrice) return true
  const seckill = asCents(form.seckillPrice)
  const shop = asCents(form.shopPrice)
  return seckill !== null && shop !== null && shop > 0n && shop <= seckill && seckill <= start
})

const canSelectMore = computed(() => selectedImages.value.length < 6)

function ensureEditable(): boolean {
  if (auth.isAuthenticated) return true
  void router.push({ path: '/auth', query: { redirect: '/workspace/publish' } })
  return false
}

function validate(): boolean {
  if (!form.title.trim() || !form.description.trim() || !form.defects.trim()) {
    ElMessage.warning('请填写标题、描述和已知瑕疵')
    return false
  }
  if (!priceValid.value) {
    ElMessage.warning('价格必须满足 0 < 商城价 ≤ 秒杀价 ≤ 起拍价')
    return false
  }
  const scheduleError = validateScheduledStart(form.scheduledStart)
  if (scheduleError) {
    ElMessage.warning(scheduleError)
    return false
  }
  return true
}

function handleFiles(event: Event): void {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files || [])
  input.value = ''
  for (const file of files) {
    if (selectedImages.value.length >= 6) {
      ElMessage.warning('最多选择 6 张商品图片')
      break
    }
    try {
      validateImage(file)
      selectedImages.value.push({ file, previewUrl: URL.createObjectURL(file), uploaded: false })
    } catch (error) {
      ElMessage.warning(errorMessage(error))
    }
  }
  uploadError.value = ''
}

function removeImage(index: number): void {
  const image = selectedImages.value[index]
  if (!image || image.uploaded) return
  URL.revokeObjectURL(image.previewUrl)
  selectedImages.value.splice(index, 1)
}

async function generateDraft(): Promise<void> {
  if (!ensureEditable() || generating.value) return
  if (!form.sellerDescription.trim()) {
    ElMessage.warning('请先用自然语言描述物品')
    return
  }
  generating.value = true
  aiError.value = ''
  try {
    const submitted = await apiRequest<{ taskId: string }>('/ai/listing-drafts', {
      method: 'POST',
      body: JSON.stringify({ sellerDescription: form.sellerDescription, imageKeys: [] }),
    })
    let finished = false
    for (let attempt = 0; attempt < 25; attempt += 1) {
      await new Promise((resolve) => window.setTimeout(resolve, 1500))
      aiTask.value = await apiRequest<AiTaskVO>(`/ai/tasks/${submitted.taskId}`)
      if (['SUCCEEDED', 'FAILED', 'FALLBACK'].includes(aiTask.value.status)) {
        finished = true
        break
      }
    }
    if (!finished) {
      aiError.value = '建议生成耗时较长，请稍后再试或继续手动填写。'
    } else if (aiTask.value && ['FAILED', 'FALLBACK'].includes(aiTask.value.status)) {
      aiError.value = aiTask.value.errorCode
        ? `发布建议生成暂不可用（${aiTask.value.errorCode}），请继续人工填写。`
        : '发布建议生成失败，请继续人工填写。'
    }
  } catch (error) {
    aiError.value = errorMessage(error)
  } finally {
    generating.value = false
  }
}

async function createDraft(): Promise<string | null> {
  if (draftId.value) return draftId.value
  if (!validate() || saving.value) return null
  saving.value = true
  try {
    const result = await apiRequestWithMeta<void>('/listings', {
      method: 'POST',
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
        seckillPrice: form.seckillPrice || null,
        shopPrice: form.shopPrice || null,
        chatEnabled: form.chatEnabled,
      }),
    })
    const location = result.response.headers.get('Location') || ''
    draftId.value = location.split('/').pop() || null
    if (!draftId.value) throw new Error('草稿已创建，但未读取到商品编号')
    return draftId.value
  } catch (error) {
    ElMessage.error(errorMessage(error))
    return null
  } finally {
    saving.value = false
  }
}

async function uploadSelectedImages(id: string): Promise<void> {
  if (uploading.value) return
  uploading.value = true
  uploadError.value = ''
  try {
    for (const [index, image] of selectedImages.value.entries()) {
      if (image.uploaded) continue
      await uploadListingImage(id, image.file, index)
      image.uploaded = true
    }
  } catch (error) {
    uploadError.value = errorMessage(error)
    throw error
  } finally {
    uploading.value = false
  }
}

async function saveAndManage(): Promise<void> {
  if (!ensureEditable()) return
  const id = await createDraft()
  if (!id) return
  try {
    await uploadSelectedImages(id)
    ElMessage.success('草稿已保存')
    await router.push(`/workspace/listings/${id}`)
  } catch {
    ElMessage.warning('草稿已保存，可在拍品管理页重试上传图片')
    await router.push(`/workspace/listings/${id}`)
  }
}

async function submitReview(): Promise<void> {
  if (!ensureEditable()) return
  if (!selectedImages.value.length && !draftId.value) {
    ElMessage.warning('请至少选择一张商品图片，或先保存草稿后再补充')
    return
  }
  const id = await createDraft()
  if (!id) return
  try {
    await uploadSelectedImages(id)
    const result = await apiRequest<{ reviewTaskId: string }>(`/listings/${id}/submissions`, { method: 'POST' })
    ElMessage.success(`已提交审核，任务编号 ${result.reviewTaskId}`)
    await router.push(`/workspace/listings/${id}`)
  } catch (error) {
    if (uploadError.value) {
      ElMessage.warning('图片上传未完成，草稿已保存，可在拍品管理页重试')
      await router.push(`/workspace/listings/${id}`)
      return
    }
    ElMessage.error(errorMessage(error))
  }
}

onBeforeUnmount(() => {
  for (const image of selectedImages.value) URL.revokeObjectURL(image.previewUrl)
})
</script>

<template>
  <div class="space-y-6">
    <PageHeading
      title="发布物品"
      description="先通过公开拍卖冲高溢价，未拍出可自动衔接 24h 限时秒杀与一口价商城，帮你的物品卖出理想价格。"
    >
      <template #actions><StatusPill text="实拍核验上架" tone="success" /></template>
    </PageHeading>

    <div class="grid gap-6 xl:grid-cols-12">
      <!-- 主表单 -->
      <section class="space-y-4 rounded-xl border border-slate-200/80 bg-white p-5 xl:col-span-8">
        <div class="flex items-center justify-between border-b border-slate-100 pb-3">
          <h2 class="text-sm font-bold text-slate-900">物品信息与三渠道定价</h2>
          <span class="font-mono text-xs" :class="priceValid ? 'text-emerald-700' : 'text-red-600'">
            {{ form.autoDowngrade ? priceSummary : '未拍出后手动处理' }} · {{ priceValid ? '价格合理' : '请补全价格' }}
          </span>
        </div>

        <div>
          <label class="mb-1 block text-xs font-semibold text-slate-700">标题</label>
          <input v-model="form.title" maxlength="160" placeholder="写清品牌、型号与关键卖点" class="w-full rounded-lg border border-slate-200 px-3 py-2 text-sm outline-none focus:border-slate-900" />
        </div>

        <div class="grid gap-4 sm:grid-cols-2">
          <div>
            <label class="mb-1 block text-xs font-semibold text-slate-700">分类</label>
            <select v-model="form.categoryCode" class="w-full rounded-lg border border-slate-200 bg-white px-3 py-2 text-sm outline-none focus:border-slate-900">
              <option v-for="cat in categories" :key="cat.code" :value="cat.code">{{ cat.label }}</option>
            </select>
          </div>
          <div>
            <label class="mb-1 block text-xs font-semibold text-slate-700">成色</label>
            <select v-model="form.conditionCode" class="w-full rounded-lg border border-slate-200 bg-white px-3 py-2 text-sm outline-none focus:border-slate-900">
              <option v-for="[value, label] in conditions" :key="value" :value="value">{{ label }}</option>
            </select>
          </div>
        </div>

        <div>
          <label class="mb-1 block text-xs font-semibold text-slate-700">详细描述</label>
          <textarea v-model="form.description" rows="4" maxlength="5000" placeholder="说明来源、使用情况、功能状态与随附配件" class="w-full rounded-lg border border-slate-200 px-3 py-2 text-sm outline-none focus:border-slate-900" />
        </div>

        <div>
          <label class="mb-1 block text-xs font-semibold text-slate-700">已知瑕疵（必填披露）</label>
          <textarea v-model="form.defects" rows="2" maxlength="2000" placeholder="逐项写明划痕、磨损或缺失；无明显瑕疵请明确说明" class="w-full rounded-lg border border-slate-200 px-3 py-2 text-sm outline-none focus:border-slate-900" />
        </div>

        <div class="grid gap-3 sm:grid-cols-3">
          <div>
            <label class="mb-1 block text-xs font-semibold text-slate-700">起拍价 (¥)</label>
            <input v-model="form.startPrice" inputmode="decimal" placeholder="0.00" class="w-full rounded-lg border border-slate-200 px-3 py-2 font-mono text-sm outline-none focus:border-slate-900" />
          </div>
          <div>
            <label class="mb-1 block text-xs font-semibold text-slate-700">秒杀价 (¥)</label>
            <input v-model="form.seckillPrice" inputmode="decimal" placeholder="≤ 起拍价" class="w-full rounded-lg border border-slate-200 px-3 py-2 font-mono text-sm outline-none focus:border-slate-900" />
          </div>
          <div>
            <label class="mb-1 block text-xs font-semibold text-slate-700">商城价 (¥)</label>
            <input v-model="form.shopPrice" inputmode="decimal" placeholder="≤ 秒杀价" class="w-full rounded-lg border border-slate-200 px-3 py-2 font-mono text-sm outline-none focus:border-slate-900" />
          </div>
        </div>

        <div class="grid gap-4 sm:grid-cols-2">
          <div>
            <label class="mb-1 block text-xs font-semibold text-slate-700">拍卖时长</label>
            <select v-model="form.durationHours" class="w-full rounded-lg border border-slate-200 bg-white px-3 py-2 text-sm outline-none focus:border-slate-900">
              <option :value="24">24 小时</option>
              <option :value="48">48 小时</option>
              <option :value="72">72 小时</option>
            </select>
          </div>
          <div>
            <label class="mb-1 block text-xs font-semibold text-slate-700">计划开拍时间</label>
            <el-date-picker
              v-model="form.scheduledStart"
              type="datetime"
              format="YYYY-MM-DD HH:mm"
              placeholder="选择开拍日期与时间"
              :clearable="false"
              :editable="false"
              :show-now="false"
              :disabled-date="schedulePicker.disabledDate"
              :disabled-hours="schedulePicker.disabledHours"
              :disabled-minutes="schedulePicker.disabledMinutes"
              class="!w-full"
            />
            <p class="mt-1 text-[11px] text-slate-400">最早可选当前时间 30 分钟后，最晚支持提前 7 天开拍</p>
          </div>
        </div>

        <div class="flex items-center justify-between rounded-xl bg-slate-50 px-4 py-3">
          <div>
            <p class="text-xs font-semibold text-slate-900">未拍出自动转秒杀与一口价</p>
            <p class="text-[11px] text-slate-500">开启后若拍卖未成交，将自动转入 24h 限时秒杀，随后转入一口价商城保底售出</p>
          </div>
          <el-switch v-model="form.autoDowngrade" />
        </div>

        <!-- 图片上传 -->
        <div class="space-y-3 border-t border-slate-100 pt-4">
          <div class="flex items-center justify-between">
            <span class="text-xs font-semibold text-slate-700">商品图片 ({{ selectedImages.length }}/6)</span>
            <button
              type="button"
              :disabled="!canSelectMore || uploading"
              class="inline-flex items-center gap-1 rounded-lg border border-slate-200 px-3 py-1.5 text-xs font-medium text-slate-700 hover:border-slate-900 disabled:opacity-40"
              @click="fileInput?.click()"
            >
              <ImagePlus :size="14" /> 选择图片
            </button>
            <input ref="fileInput" class="hidden" type="file" accept="image/jpeg,image/png,image/webp" multiple @change="handleFiles" />
          </div>
          <div v-if="selectedImages.length" class="grid grid-cols-3 gap-3 sm:grid-cols-6">
            <div v-for="(img, idx) in selectedImages" :key="img.previewUrl" class="relative h-20 overflow-hidden rounded-lg border border-slate-200">
              <img :src="img.previewUrl" :alt="`图片 ${idx + 1}`" class="h-full w-full object-cover" />
              <button
                v-if="!img.uploaded"
                type="button"
                class="absolute top-1 right-1 rounded bg-slate-900/80 p-1 text-white"
                @click="removeImage(idx)"
              >
                <Trash2 :size="12" />
              </button>
            </div>
          </div>
          <p v-if="uploadError" class="text-xs text-red-600">{{ uploadError }}</p>
        </div>
      </section>

      <!-- AI 辅助面板 -->
      <aside class="space-y-4 rounded-xl border border-slate-200/80 bg-white p-5 xl:col-span-4">
        <div class="flex items-center justify-between border-b border-slate-100 pb-3">
          <span class="inline-flex items-center gap-1.5 text-sm font-bold text-slate-900">
            <Bot :size="16" /> AI 发布草稿助手
          </span>
          <Sparkles :size="15" class="text-red-600" />
        </div>
        <div>
          <label class="mb-1.5 block text-xs font-medium text-slate-600">简单说说你要出售的物品</label>
          <textarea
            v-model="form.sellerDescription"
            rows="5"
            placeholder="例如：徕卡 M6 胶片机身，快门精准，外观轻微使用痕迹，带原装皮套和肩带"
            class="w-full rounded-lg border border-slate-200 bg-slate-50 px-3 py-2 text-xs outline-none focus:border-slate-900 focus:bg-white"
          />
        </div>
        <button
          type="button"
          :disabled="generating"
          class="flex w-full items-center justify-center gap-1.5 rounded-lg bg-slate-900 py-2.5 text-xs font-semibold text-white hover:bg-slate-800 disabled:opacity-50"
          @click="generateDraft"
        >
          <WandSparkles :size="14" /> {{ generating ? '生成中…' : '帮我写描述与定价参考' }}
        </button>

        <div v-if="aiTask" class="space-y-3 rounded-xl border border-slate-200 bg-slate-50/80 p-4 text-xs">
          <div class="flex items-center justify-between gap-2">
            <StatusPill :text="statusText(aiTask.status)" :tone="aiTask.status === 'SUCCEEDED' ? 'success' : 'warning'" />
            <button
              v-if="parsedDraft && aiTask.status === 'SUCCEEDED'"
              type="button"
              class="inline-flex items-center gap-1 rounded-full bg-slate-900 px-3 py-1 text-[11px] font-semibold text-white transition-colors hover:bg-red-600"
              @click="applyDraftToForm"
            >
              <Check :size="12" /> 一键填入左侧表单
            </button>
          </div>

          <template v-if="parsedDraft">
            <div v-if="parsedDraft.title" class="space-y-1">
              <span class="block text-[11px] font-medium text-slate-400">推荐标题</span>
              <p class="break-words text-sm font-bold text-slate-900">{{ parsedDraft.title }}</p>
            </div>

            <div v-if="parsedDraft.categoryCode || parsedDraft.conditionCode" class="flex flex-wrap gap-1.5">
              <span v-if="parsedDraft.categoryCode" class="rounded-full bg-white px-2.5 py-0.5 text-[11px] font-medium text-slate-700 ring-1 ring-slate-200">
                分类：{{ categoryText(parsedDraft.categoryCode) }}
              </span>
              <span v-if="parsedDraft.conditionCode" class="rounded-full bg-white px-2.5 py-0.5 text-[11px] font-medium text-slate-700 ring-1 ring-slate-200">
                成色：{{ conditionText(parsedDraft.conditionCode) }}
              </span>
            </div>

            <div v-if="parsedDraft.description" class="space-y-1">
              <span class="block text-[11px] font-medium text-slate-400">推荐描述</span>
              <p class="break-words whitespace-pre-wrap leading-relaxed text-slate-700">{{ parsedDraft.description }}</p>
            </div>

            <div
              v-if="parsedDraft.suggestedStartPrice || parsedDraft.suggestedSeckillPrice || parsedDraft.suggestedShopPrice"
              class="grid grid-cols-3 gap-2 rounded-lg bg-white p-2.5 ring-1 ring-slate-200/80"
            >
              <div>
                <span class="block text-[10px] text-slate-400">建议起拍</span>
                <strong class="font-mono text-xs text-slate-900">{{ formatMoneyShort(parsedDraft.suggestedStartPrice) }}</strong>
              </div>
              <div>
                <span class="block text-[10px] text-slate-400">建议秒杀</span>
                <strong class="font-mono text-xs text-slate-900">{{ formatMoneyShort(parsedDraft.suggestedSeckillPrice) }}</strong>
              </div>
              <div>
                <span class="block text-[10px] text-slate-400">建议一口价</span>
                <strong class="font-mono text-xs text-slate-900">{{ formatMoneyShort(parsedDraft.suggestedShopPrice) }}</strong>
              </div>
            </div>

            <div v-if="parsedDraft.missingInformation.length" class="space-y-1 border-t border-slate-200/80 pt-2.5">
              <span class="block text-[11px] font-semibold text-slate-600">补充这些信息会更好卖：</span>
              <ul class="list-disc space-y-1 pl-4 text-[11px] text-slate-500">
                <li v-for="(tip, idx) in parsedDraft.missingInformation" :key="idx" class="break-words">{{ tip }}</li>
              </ul>
            </div>
          </template>

          <p v-else class="leading-relaxed text-slate-500">正在帮你整理文案和建议，请稍候…</p>
        </div>
        <p v-if="aiError" class="rounded-lg bg-red-50 p-3 text-xs text-red-700">{{ aiError }}</p>
        <p class="text-[11px] leading-relaxed text-slate-400">
          AI 会帮你润色标题和详情介绍，填入表单后你仍可自由修改内容与定价。
        </p>
      </aside>
    </div>

    <div class="flex flex-col items-start justify-between gap-3 rounded-xl border border-slate-200/80 bg-white p-4 sm:flex-row sm:items-center">
      <div class="text-xs text-slate-500">
        <strong class="text-slate-900">{{ draftId ? `草稿编号 #${draftId}` : '保存草稿或直接提交人工审核' }}</strong>
        <p>提交审核至少需要 1 张图片；通过后在拍品管理页确认排期并冻结卖家保证金。</p>
      </div>
      <div class="flex items-center gap-2">
        <button type="button" :disabled="saving || uploading" class="rounded-lg border border-slate-300 bg-white px-4 py-2 text-xs font-semibold text-slate-800 hover:border-slate-900 disabled:opacity-50" @click="saveAndManage">
          {{ saving ? '保存中…' : '保存草稿' }}
        </button>
        <button type="button" :disabled="saving || uploading" class="rounded-lg bg-red-600 px-5 py-2 text-xs font-semibold text-white hover:bg-red-700 disabled:opacity-50" @click="submitReview">
          {{ uploading ? '上传中…' : '提交平台审核' }}
        </button>
      </div>
    </div>
  </div>
</template>
