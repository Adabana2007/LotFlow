<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { RotateCcw, Search, Sparkles, WandSparkles } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import LotCard from '@/components/LotCard.vue'
import StatusPill from '@/components/StatusPill.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type { CursorPage, ListingVO } from '@/types/api'
import type { ChannelType, MarketLot } from '@/types/catalog'
import { listingToMarketLot } from '@/utils/catalog'

const route = useRoute()
const router = useRouter()
const query = ref(String(route.query.q || ''))
const loading = ref(false)
const allResults = ref<MarketLot[]>([])
const error = ref('')
const apiMessage = ref('输入自然语言描述（品牌、成色、预算或使用场景），后端自动执行语义检索与关键词补全。')
const selectedChannels = ref<Record<ChannelType, boolean>>({ auction: true, seckill: true, shop: true })
const minPrice = ref('')
const maxPrice = ref('')
const condition = ref('')
const suggestions = ['500 元以内的胶片相机', '带原盒的复古掌机', '成色好的手办模型', '适合送人的手作陶瓷杯']

const results = computed(() =>
  allResults.value.filter((lot) => {
    if (!selectedChannels.value[lot.channel]) return false
    if (condition.value && lot.conditionCode !== condition.value) return false
    const price = Number(lot.price)
    if (minPrice.value && price < Number(minPrice.value)) return false
    if (maxPrice.value && price > Number(maxPrice.value)) return false
    return true
  }),
)

async function searchListings(): Promise<void> {
  const text = query.value.trim()
  if (!text) return
  loading.value = true
  error.value = ''
  void router.replace({ query: { q: text } })
  try {
    const page = await apiRequest<CursorPage<ListingVO>>(`/search/listings?q=${encodeURIComponent(text)}&limit=20`)
    if (page.items.length) {
      allResults.value = page.items.map((listing, index) => listingToMarketLot(listing, null, index))
      apiMessage.value = `共检索到 ${page.items.length} 件相关商品（支持语义理解与关键词降级融合）。`
    } else {
      allResults.value = []
      apiMessage.value = '未找到匹配商品，建议放宽价格或更换更直接的物品关键词。'
    }
  } catch (cause) {
    allResults.value = []
    error.value = errorMessage(cause)
    apiMessage.value = `检索失败：${error.value}`
  } finally {
    loading.value = false
  }
}

function resetFilters(): void {
  selectedChannels.value = { auction: true, seckill: true, shop: true }
  minPrice.value = ''
  maxPrice.value = ''
  condition.value = ''
}

onMounted(() => {
  if (route.query.q) void searchListings()
})
</script>

<template>
  <div class="space-y-6">
    <PageHeading
      eyebrow="AI DISCOVERY"
      title="AI 语义找物"
      description="用一句话描述你想找的旧物，后端通过自然语言语义理解与关键词混合检索匹配在售拍品。"
    >
      <template #actions>
        <StatusPill text="语义 + 关键词融合" tone="success" />
      </template>
    </PageHeading>

    <section class="rounded-2xl border border-slate-200/80 bg-white p-5">
      <form class="flex flex-col gap-3 sm:flex-row" @submit.prevent="searchListings">
        <label class="relative flex-1">
          <Search :size="17" class="pointer-events-none absolute top-1/2 left-3.5 -translate-y-1/2 text-slate-400" />
          <input
            v-model="query"
            placeholder="例如：想找一台能正常拍摄、500 元以内的胶片相机"
            class="h-11 w-full rounded-xl border border-slate-200 bg-slate-50 pr-4 pl-10 text-sm text-slate-900 outline-none transition-colors focus:border-slate-900 focus:bg-white"
          />
        </label>
        <button
          type="submit"
          :disabled="loading"
          class="inline-flex h-11 items-center justify-center gap-2 rounded-xl bg-slate-900 px-6 text-sm font-semibold text-white transition-colors hover:bg-slate-800 disabled:opacity-50"
        >
          <WandSparkles :size="15" /> {{ loading ? '检索中…' : '开始找物' }}
        </button>
      </form>
      <div class="mt-3 flex flex-wrap items-center gap-2">
        <span class="text-xs text-slate-400">试试这样搜：</span>
        <button
          v-for="item in suggestions"
          :key="item"
          type="button"
          class="rounded-full border border-slate-200 bg-slate-50 px-3 py-1 text-xs text-slate-600 transition-colors hover:border-slate-900 hover:bg-white hover:text-slate-900"
          @click="query = item; searchListings()"
        >
          {{ item }}
        </button>
      </div>
    </section>

    <div class="grid gap-6 lg:grid-cols-12">
      <aside class="lg:col-span-3">
        <div class="space-y-5 rounded-xl border border-slate-200/80 bg-white p-5">
          <div class="flex items-center justify-between border-b border-slate-100 pb-3">
            <h3 class="text-sm font-bold text-slate-900">筛选条件</h3>
            <button
              type="button"
              class="inline-flex items-center gap-1 text-xs text-slate-500 hover:text-slate-900"
              @click="resetFilters"
            >
              <RotateCcw :size="12" /> 重置
            </button>
          </div>

          <div class="space-y-2">
            <p class="text-xs font-semibold text-slate-700">渠道</p>
            <label class="flex items-center gap-2 text-xs text-slate-600">
              <input v-model="selectedChannels.auction" type="checkbox" class="rounded border-slate-300" /> 公开拍卖
            </label>
            <label class="flex items-center gap-2 text-xs text-slate-600">
              <input v-model="selectedChannels.seckill" type="checkbox" class="rounded border-slate-300" /> 24h 秒杀
            </label>
            <label class="flex items-center gap-2 text-xs text-slate-600">
              <input v-model="selectedChannels.shop" type="checkbox" class="rounded border-slate-300" /> 30d 一口价商城
            </label>
          </div>

          <div class="space-y-2">
            <p class="text-xs font-semibold text-slate-700">价格区间 (¥)</p>
            <div class="grid grid-cols-2 gap-2">
              <input
                v-model="minPrice"
                inputmode="decimal"
                placeholder="最低"
                class="w-full rounded-lg border border-slate-200 px-2.5 py-1.5 font-mono text-xs outline-none focus:border-slate-900"
              />
              <input
                v-model="maxPrice"
                inputmode="decimal"
                placeholder="最高"
                class="w-full rounded-lg border border-slate-200 px-2.5 py-1.5 font-mono text-xs outline-none focus:border-slate-900"
              />
            </div>
          </div>

          <div class="space-y-2">
            <p class="text-xs font-semibold text-slate-700">成色</p>
            <div class="flex flex-wrap gap-1.5">
              <button
                v-for="item in [
                  { code: 'NEW', label: '全新' },
                  { code: 'LIKE_NEW', label: '近全新' },
                  { code: 'GOOD', label: '正常使用' },
                ]"
                :key="item.code"
                type="button"
                class="rounded-full px-2.5 py-1 text-xs font-medium transition-colors"
                :class="
                  condition === item.code
                    ? 'bg-slate-900 text-white'
                    : 'border border-slate-200 text-slate-600 hover:border-slate-400'
                "
                @click="condition = condition === item.code ? '' : item.code"
              >
                {{ item.label }}
              </button>
            </div>
          </div>

          <div class="rounded-lg bg-slate-50 p-3 text-[11px] leading-relaxed text-slate-500">
            <span class="inline-flex items-center gap-1 font-semibold text-slate-700">
              <Sparkles :size="12" /> 检索边界
            </span>
            <p class="mt-1">AI 仅参与语义检索与排序，不会自动修改商品价格或代为下单。</p>
          </div>
        </div>
      </aside>

      <section class="space-y-4 lg:col-span-9">
        <div class="flex items-center justify-between">
          <p class="text-xs text-slate-500">{{ apiMessage }}</p>
          <span class="font-mono text-xs font-semibold text-slate-700 tabular-nums">{{ results.length }} 件</span>
        </div>

        <div v-if="loading" class="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
          <div v-for="n in 3" :key="n" class="h-64 animate-pulse rounded-xl border border-slate-200 bg-white" />
        </div>

        <div v-else-if="results.length" class="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
          <LotCard v-for="lot in results" :key="lot.id" :lot="lot" compact />
        </div>

        <EmptyState
          v-else
          :title="error ? '检索服务暂不可用' : '暂无匹配拍品'"
          :description="error || '请输入关键词开始检索，或尝试减少左侧筛选条件。'"
        />
      </section>
    </div>
  </div>
</template>
