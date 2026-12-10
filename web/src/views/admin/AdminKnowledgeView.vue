<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  ArrowRight,
  BookOpenCheck,
  DatabaseZap,
  FileText,
  FlaskConical,
  RefreshCw,
  Search,
  Upload,
} from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import StatusPill from '@/components/StatusPill.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type {
  KnowledgeDebugResultVO,
  KnowledgeDocumentVO,
  KnowledgeIndexVO,
} from '@/types/api'

const loading = ref(true)
const rebuilding = ref(false)
const searching = ref(false)
const uploading = ref(false)
const uploadVisible = ref(false)
const loadError = ref('')

const status = ref<KnowledgeIndexVO | null>(null)
const documents = ref<KnowledgeDocumentVO[]>([])
const debugQuery = ref('拍卖最后 2 分钟出价会触发防狙击延拍吗？违约保证金怎么赔付？')
const debugTopK = ref(5)
const debugResult = ref<KnowledgeDebugResultVO | null>(null)

const uploadForm = reactive({
  filename: '13-custom-policy.md',
  documentType: 'PLATFORM_RULE',
  content: '# 新增平台规则说明\n\n## 核心条款\n请在此输入平台规则正文，保存后可一键更新知识库索引。',
  triggerRebuild: true,
})

async function load(): Promise<void> {
  loading.value = true
  loadError.value = ''
  try {
    const [idx, docsResp] = await Promise.all([
      apiRequest<KnowledgeIndexVO>('/admin/ai/knowledge-index'),
      apiRequest<{ items: KnowledgeDocumentVO[] }>('/admin/knowledge/documents').catch(() => ({ items: [] })),
    ])
    status.value = idx
    documents.value = docsResp.items || []
  } catch (error) {
    loadError.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

async function rebuild(): Promise<void> {
  if (rebuilding.value) return
  try {
    await ElMessageBox.confirm(
      '重建将重新切分文档、更新知识库索引并平滑切换生效版本，不影响正常交易。',
      '确认重建知识库索引',
      { confirmButtonText: '开始重建', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  rebuilding.value = true
  try {
    await apiRequest<void>('/admin/ai/knowledge-index/rebuilds', { method: 'POST' })
    for (let i = 0; i < 10; i += 1) {
      await new Promise((resolve) => window.setTimeout(resolve, 1000))
      await load()
      if (status.value?.ready && !status.value.lastError) break
    }
    ElMessage.success(status.value?.ready ? '知识库索引已就绪' : '重建任务已异步提交')
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    rebuilding.value = false
  }
}

async function runDebugSearch(): Promise<void> {
  if (!debugQuery.value.trim() || searching.value) return
  searching.value = true
  try {
    debugResult.value = await apiRequest<KnowledgeDebugResultVO>('/admin/knowledge/debug-search', {
      method: 'POST',
      body: JSON.stringify({ query: debugQuery.value.trim(), topK: debugTopK.value, documentType: 'PLATFORM_RULE' }),
    })
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    searching.value = false
  }
}

async function submitUpload(): Promise<void> {
  if (uploading.value) return
  if (!uploadForm.filename.endsWith('.md') || !uploadForm.content.trim()) {
    ElMessage.warning('文件名须以 .md 结尾且正文不能为空')
    return
  }
  uploading.value = true
  try {
    await apiRequest('/admin/knowledge/documents', {
      method: 'POST',
      body: JSON.stringify(uploadForm),
    })
    uploadVisible.value = false
    ElMessage.success(uploadForm.triggerRebuild ? '文档已保存并触发重建索引' : '文档已保存')
    await load()
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    uploading.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="space-y-6">
    <PageHeading
      eyebrow="KNOWLEDGE BASE"
      title="知识库与检索调试"
      description="维护平台规则文档、更新知识库索引，并在线测试问答检索的命中与排序效果。"
    >
      <template #actions>
        <StatusPill :text="status?.ready ? '索引已就绪' : '索引不可用'" :tone="status?.ready ? 'success' : 'warning'" dot />
        <button type="button" class="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-3 py-1.5 text-xs font-semibold text-slate-800 hover:border-slate-900" @click="uploadVisible = true">
          <Upload :size="13" /> 上传规则文档
        </button>
        <button type="button" :disabled="rebuilding" class="inline-flex items-center gap-1.5 rounded-lg bg-slate-900 px-3.5 py-1.5 text-xs font-semibold text-white hover:bg-slate-800 disabled:opacity-50" @click="rebuild">
          <RefreshCw :size="13" :class="{ 'animate-spin': rebuilding }" /> {{ rebuilding ? '重建中…' : '重建索引' }}
        </button>
      </template>
    </PageHeading>

    <!-- 索引状态卡 -->
    <div class="grid gap-4 sm:grid-cols-3">
      <div class="rounded-xl border border-slate-200/80 bg-white p-5">
        <div class="flex items-center gap-2 text-xs text-slate-500"><BookOpenCheck :size="15" /> 当前活动版本</div>
        <p class="mt-2 font-mono text-lg font-bold text-slate-900">{{ status?.activeVersion || '尚未激活' }}</p>
      </div>
      <div class="rounded-xl border border-slate-200/80 bg-white p-5">
        <div class="flex items-center gap-2 text-xs text-slate-500"><DatabaseZap :size="15" /> 检索模式</div>
        <p class="mt-2 text-sm font-bold text-slate-900">多路融合检索 + 智能精排</p>
        <p class="mt-0.5 text-[11px] text-slate-400">支持低相关度自动拦截与溯源引用</p>
      </div>
      <div class="rounded-xl border border-slate-200/80 bg-white p-5">
        <div class="flex items-center gap-2 text-xs text-slate-500"><FileText :size="15" /> 已托管规则文档</div>
        <p class="mt-2 font-mono text-lg font-bold text-slate-900 tabular-nums">{{ documents.length }} 篇</p>
      </div>
    </div>

    <!-- 检索召回与精排同屏对比 -->
    <section class="rounded-2xl border border-slate-200 bg-white p-6">
      <div class="flex flex-wrap items-center justify-between gap-2 border-b border-slate-100 pb-4">
        <div class="flex items-center gap-2">
          <FlaskConical :size="17" class="text-red-600" />
          <div>
            <h2 class="text-sm font-bold text-slate-900">知识检索效果调试</h2>
            <p class="text-xs text-slate-500">输入测试问题，同屏对比左列「初筛结果」与右列「智能精排」的命中与排序变化。</p>
          </div>
        </div>
        <div v-if="debugResult" class="flex items-center gap-2 font-mono text-[11px]">
          <StatusPill :text="debugResult.hybridEnabled ? '多路融合已开启' : '基础检索'" tone="success" />
          <span class="rounded bg-slate-100 px-2 py-0.5 text-slate-600">
            通过阈值 {{ debugResult.rerankThreshold }}
          </span>
        </div>
      </div>

      <form class="mt-4 flex flex-col gap-2 sm:flex-row" @submit.prevent="runDebugSearch">
        <label class="relative flex-1">
          <Search :size="15" class="pointer-events-none absolute top-1/2 left-3.5 -translate-y-1/2 text-slate-400" />
          <input
            v-model="debugQuery"
            placeholder="输入测试问题，查看初筛命中与智能精排的相关度评分"
            class="h-10 w-full rounded-xl border border-slate-200 bg-slate-50 pr-4 pl-10 text-xs outline-none focus:border-slate-900 focus:bg-white"
          />
        </label>
        <select v-model.number="debugTopK" class="h-10 rounded-xl border border-slate-200 bg-white px-3 font-mono text-xs">
          <option :value="3">前 3 条</option>
          <option :value="5">前 5 条</option>
          <option :value="8">前 8 条</option>
        </select>
        <button type="submit" :disabled="searching" class="h-10 rounded-xl bg-slate-900 px-5 text-xs font-semibold text-white hover:bg-red-600 disabled:opacity-50">
          {{ searching ? '检索中…' : '执行检索对比' }}
        </button>
      </form>

      <div v-if="debugResult" class="mt-5 grid gap-5 lg:grid-cols-2">
        <!-- 左：初筛结果 -->
        <div class="space-y-2.5">
          <h3 class="text-xs font-bold tracking-wider text-slate-500">
            阶段一 · 初筛候选结果
          </h3>
          <div
            v-for="item in debugResult.initialRecall"
            :key="`init-${item.rank}`"
            class="rounded-xl border border-slate-200 bg-slate-50/60 p-3.5 text-xs"
          >
            <div class="flex items-center justify-between gap-2">
              <span class="font-mono font-bold text-slate-900">#{{ item.rank }} · {{ item.title }}</span>
              <span class="font-mono text-[11px] text-slate-500">初筛分 {{ item.rrfScore ?? '—' }}</span>
            </div>
            <p class="mt-0.5 font-mono text-[10px] text-slate-400">{{ item.sourcePath }}</p>
            <p class="mt-2 line-clamp-3 leading-relaxed text-slate-600">{{ item.excerpt }}</p>
          </div>
          <p v-if="!debugResult.initialRecall.length" class="rounded-lg bg-slate-50 p-4 text-xs text-slate-400">未召回候选片段。</p>
        </div>

        <!-- 右：智能精排 -->
        <div class="space-y-2.5">
          <h3 class="text-xs font-bold tracking-wider text-emerald-700">
            阶段二 · 智能精排与质量过滤
          </h3>
          <div
            v-for="item in debugResult.reranked"
            :key="`rerank-${item.rank}`"
            class="rounded-xl border p-3.5 text-xs"
            :class="item.passedThreshold ? 'border-emerald-200 bg-emerald-50/40' : 'border-slate-200 bg-slate-50/40 opacity-70'"
          >
            <div class="flex items-center justify-between gap-2">
              <span class="inline-flex items-center gap-1.5 font-mono font-bold text-slate-900">
                <span>#{{ item.rank }}</span>
                <span v-if="item.initialRank && item.initialRank !== item.rank" class="inline-flex items-center gap-0.5 rounded bg-white px-1.5 py-0.5 text-[10px] text-slate-600 ring-1 ring-slate-200">
                  原#{{ item.initialRank }} <ArrowRight :size="10" /> #{{ item.rank }}
                </span>
                <span class="truncate">{{ item.title }}</span>
              </span>
              <StatusPill
                :text="`${(item.rerankScore ?? 0).toFixed(3)} · ${item.passedThreshold ? '通过' : '低于阈值'}`"
                :tone="item.passedThreshold ? 'success' : 'neutral'"
              />
            </div>
            <p class="mt-0.5 font-mono text-[10px] text-slate-400">{{ item.sourcePath }}</p>
            <p class="mt-2 line-clamp-3 leading-relaxed text-slate-700">{{ item.excerpt }}</p>
          </div>
          <p v-if="!debugResult.reranked.length" class="rounded-lg bg-slate-50 p-4 text-xs text-slate-400">未返回精排结果。</p>
        </div>
      </div>
    </section>

    <!-- 已托管知识库文档列表 -->
    <section class="overflow-hidden rounded-xl border border-slate-200/80 bg-white">
      <div class="border-b border-slate-100 px-5 py-3.5">
        <h2 class="text-sm font-bold text-slate-900">知识库文档清单</h2>
      </div>
      <div class="divide-y divide-slate-100">
        <div v-for="doc in documents" :key="doc.filename" class="flex items-center justify-between px-5 py-3 text-xs">
          <div class="flex items-center gap-2.5">
            <FileText :size="14" class="text-slate-400" />
            <span class="font-mono font-medium text-slate-900">{{ doc.relativePath || doc.filename }}</span>
            <StatusPill :text="doc.documentType" tone="neutral" />
          </div>
          <span class="font-mono text-[11px] text-slate-400 tabular-nums">{{ Math.max(1, Math.round(doc.sizeBytes / 1024)) }} KB</span>
        </div>
        <p v-if="!documents.length && !loading" class="p-6 text-center text-xs text-slate-400">
          {{ loadError || '暂无文档记录，请稍后刷新重试。' }}
        </p>
      </div>
    </section>

    <ElDialog v-model="uploadVisible" title="上传知识库规则文档" width="560px">
      <div class="space-y-3 text-xs">
        <div class="grid gap-3 sm:grid-cols-2">
          <div>
            <label class="mb-1 block font-semibold text-slate-700">文件名（须以 .md 结尾）</label>
            <input v-model="uploadForm.filename" class="w-full rounded-lg border border-slate-200 px-3 py-2 font-mono" />
          </div>
          <div>
            <label class="mb-1 block font-semibold text-slate-700">文档分类</label>
            <select v-model="uploadForm.documentType" class="w-full rounded-lg border border-slate-200 bg-white px-3 py-2">
              <option value="PLATFORM_RULE">平台交易规则</option>
              <option value="CONTRABAND">违禁品风控规则</option>
            </select>
          </div>
        </div>
        <div>
          <label class="mb-1 block font-semibold text-slate-700">规则正文</label>
          <textarea v-model="uploadForm.content" rows="8" class="w-full rounded-lg border border-slate-200 p-3 font-mono text-xs" />
        </div>
        <div class="flex items-center justify-between rounded-lg bg-slate-50 px-3 py-2">
          <span class="text-slate-600">保存后立即更新知识库索引</span>
          <el-switch v-model="uploadForm.triggerRebuild" />
        </div>
      </div>
      <template #footer>
        <button type="button" class="mr-2 rounded-lg border border-slate-200 px-4 py-2 text-xs" @click="uploadVisible = false">取消</button>
        <button type="button" :disabled="uploading" class="rounded-lg bg-slate-900 px-4 py-2 text-xs font-semibold text-white" @click="submitUpload">
          {{ uploading ? '上传中…' : '保存文档' }}
        </button>
      </template>
    </ElDialog>
  </div>
</template>
