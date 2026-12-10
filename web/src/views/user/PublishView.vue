<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Bot, ImagePlus, Sparkles, Trash2, WandSparkles } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import StatusPill from '@/components/StatusPill.vue'
import { apiRequest, apiRequestWithMeta, errorMessage } from '@/api/client'
import { useAuthStore } from '@/stores/auth'
import type { AiTaskVO } from '@/types/api'
import { statusText, toDateTimeLocal } from '@/utils/format'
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

const categories = [
  ['CAMERA', '相机与影像'],
  ['CARD', '收藏卡'],
  ['FIGURE', '手办与模型'],
  ['INSTRUMENT', '乐器'],
  ['GAME_CONSOLE', '复古游戏机'],
  ['HANDICRAFT', '手工作品'],
  ['COLLECTIBLE', '收藏品'],
  ['FASHION', '服饰与配饰'],
  ['HOME', '家居器物'],
  ['OTHER', '其他物品'],
] as const

const conditions = [
  ['NEW', '全新'],
  ['LIKE_NEW', '近全新'],
  ['GOOD', '正常使用'],
  ['FAIR', '使用痕迹明显'],
  ['POOR', '功能或外观问题较多'],
  ['FOR_PARTS', '仅作配件'],
] as const

const form = reactive({
  title: '',
  categoryCode: 'CAMERA',
  conditionCode: 'GOOD',
  description: '',
  defects: '',
  startPrice: '',
  seckillPrice: '',
  shopPrice: '',
  durationHours: 72,
  scheduledStart: toDateTimeLocal(new Date(Date.now() + 24 * 60 * 60_000)),
  autoDowngrade: true,
  chatEnabled: true,
  sellerDescription: '',
})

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
  const scheduled = new Date(form.scheduledStart).getTime()
  if (!Number.isFinite(scheduled) || scheduled <= Date.now()) {
    ElMessage.warning('计划开拍时间必须晚于当前时间')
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
        scheduledStart: new Date(form.scheduledStart).toISOString(),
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
      eyebrow="PUBLISH LOT"
      title="发起拍卖"
      description="所有商品必须先通过拍卖进入流转；AI 辅助生成结构化发布建议，最终内容与价格由卖家确认。"
    >
      <template #actions><StatusPill text="人工最终确认" tone="success" /></template>
    </PageHeading>

    <div class="grid gap-6 xl:grid-cols-12">
      <!-- 主表单 -->
      <section class="space-y-4 rounded-xl border border-slate-200/80 bg-white p-5 xl:col-span-8">
        <div class="flex items-center justify-between border-b border-slate-100 pb-3">
          <h2 class="text-sm font-bold text-slate-900">拍品信息与价格链</h2>
          <span class="font-mono text-xs" :class="priceValid ? 'text-emerald-700' : 'text-red-600'">
            {{ form.autoDowngrade ? priceSummary : '流拍后手动决定' }} · {{ priceValid ? '校验通过' : '请补全价格' }}
          </span>
        </div>

        <div>
          <label class="mb-1 block text-xs font-semibold text-slate-700">标题</label>
          <input v-model="form.title" maxlength="160" placeholder="写清品牌、型号与物品类型" class="w-full rounded-lg border border-slate-200 px-3 py-2 text-sm outline-none focus:border-slate-900" />
        </div>

        <div class="grid gap-4 sm:grid-cols-2">
          <div>
            <label class="mb-1 block text-xs font-semibold text-slate-700">类目</label>
            <select v-model="form.categoryCode" class="w-full rounded-lg border border-slate-200 bg-white px-3 py-2 text-sm outline-none focus:border-slate-900">
              <option v-for="[value, label] in categories" :key="value" :value="value">{{ label }}</option>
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
            <input v-model="form.scheduledStart" type="datetime-local" class="w-full rounded-lg border border-slate-200 px-3 py-2 font-mono text-sm outline-none focus:border-slate-900" />
          </div>
        </div>

        <div class="flex items-center justify-between rounded-xl bg-slate-50 px-4 py-3">
          <div>
            <p class="text-xs font-semibold text-slate-900">流拍后自动降级</p>
            <p class="text-[11px] text-slate-500">授权后自动依次流转：拍卖 → 24h 秒杀 → 30d 商城 → 退回库存</p>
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
          <label class="mb-1.5 block text-xs font-medium text-slate-600">用口语描述你的物品</label>
          <textarea
            v-model="form.sellerDescription"
            rows="5"
            placeholder="例如：闲置胶片相机，快门正常，边角有轻微掉漆，带原装皮套"
            class="w-full rounded-lg border border-slate-200 bg-slate-50 px-3 py-2 text-xs outline-none focus:border-slate-900 focus:bg-white"
          />
        </div>
        <button
          type="button"
          :disabled="generating"
          class="flex w-full items-center justify-center gap-1.5 rounded-lg bg-slate-900 py-2.5 text-xs font-semibold text-white hover:bg-slate-800 disabled:opacity-50"
          @click="generateDraft"
        >
          <WandSparkles :size="14" /> {{ generating ? '异步生成中…' : '生成发布建议' }}
        </button>

        <div v-if="aiTask" class="space-y-2 rounded-xl border border-slate-200 bg-slate-50 p-3.5 text-xs">
          <StatusPill :text="statusText(aiTask.status)" :tone="aiTask.status === 'SUCCEEDED' ? 'success' : 'warning'" />
          <p class="whitespace-pre-wrap leading-relaxed text-slate-700">{{ aiTask.outputSummary || '正在排队生成，请稍候…' }}</p>
        </div>
        <p v-if="aiError" class="rounded-lg bg-red-50 p-3 text-xs text-red-700">{{ aiError }}</p>
        <p class="text-[11px] leading-relaxed text-slate-400">
          AI 仅生成结构化整理建议与遗漏项提醒，不会自动替你提交表单或定价。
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
