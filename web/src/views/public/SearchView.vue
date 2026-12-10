<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { RotateCcw, Search } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import LotCard from '@/components/LotCard.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type { CursorPage, ListingVO } from '@/types/api'
import type { ChannelType, MarketLot } from '@/types/catalog'
import { listingToMarketLot } from '@/utils/catalog'
import { CORE_CATEGORIES } from '@/utils/format'

const route = useRoute()
const router = useRouter()
const query = ref(String(route.query.q || ''))
const loading = ref(false)
const allResults = ref<MarketLot[]>([])
const error = ref('')
const resultHint = ref('支持直接搜品名、品牌或描述你想找的物品。')
const selectedChannels = ref<Record<ChannelType, boolean>>({ auction: true, seckill: true, shop: true })
const selectedCategory = ref(String(route.query.category || ''))
const minPrice = ref('')
const maxPrice = ref('')
const condition = ref('')
const suggestions = ['徕卡胶片相机', '黑胶唱机', '机械腕表', '限量潮玩手办', '复古掌机']

const results = computed(() =>
  allResults.value.filter((lot) => {
    if (!selectedChannels.value[lot.channel]) return false
    if (selectedCategory.value && lot.categoryCode !== selectedCategory.value) return false
    if (condition.value && lot.conditionCode !== condition.value) return false
    const price = Number(lot.price)
    if (minPrice.value && price < Number(minPrice.value)) return false
    if (maxPrice.value && price > Number(maxPrice.value)) return false
    return true
  }),
)

async function searchListings(): Promise<void> {
  const text = query.value.trim()
  loading.value = true
  error.value = ''
  if (text) {
    void router.replace({ query: { q: text, ...(selectedCategory.value ? { category: selectedCategory.value } : {}) } })
  }
  try {
    const endpoint = text
      ? `/search/listings?q=${encodeURIComponent(text)}&limit=30`
      : '/listings?limit=40'
    const page = await apiRequest<CursorPage<ListingVO>>(endpoint)
    if (page.items.length) {
      allResults.value = page.items.map((listing, index) => listingToMarketLot(listing, null, index))
      resultHint.value = text
        ? `为你找到 ${page.items.length} 件与「${text}」相关的在售物品`
        : `当前为你展示全部 ${page.items.length} 件在售好物`
    } else {
      allResults.value = []
      resultHint.value = '没有找到匹配的物品，试试换个更简短的关键词或放宽筛选条件。'
    }
  } catch (cause) {
    allResults.value = []
    error.value = errorMessage(cause)
    resultHint.value = `搜索失败：${error.value}`
  } finally {
    loading.value = false
  }
}

function resetFilters(): void {
  selectedChannels.value = { auction: true, seckill: true, shop: true }
  selectedCategory.value = ''
  minPrice.value = ''
  maxPrice.value = ''
  condition.value = ''
}

watch(
  () => route.query.q,
  (val) => {
    const next = String(val || '')
    if (next !== query.value) {
      query.value = next
      void searchListings()
    }
  },
)

onMounted(() => {
  void searchListings()
})
</script>

<template>
  <div class="space-y-6">
    <PageHeading
      title="搜索物品"
      description="同时覆盖实时拍卖、24h 限时秒杀与精选一口价商城，支持按分类、价格与成色筛选。"
    />

    <section class="rounded-2xl border border-slate-200/80 bg-white p-5">
      <form class="flex flex-col gap-3 sm:flex-row" @submit.prevent="searchListings">
        <label class="relative flex-1">
          <Search :size="17" class="pointer-events-none absolute top-1/2 left-3.5 -translate-y-1/2 text-slate-400" />
          <input
            v-model="query"
            placeholder="搜手机、相机、潮玩、腕表、乐器，或直接描述想找的好物"
            class="h-11 w-full rounded-full border border-slate-200 bg-slate-50 pr-4 pl-10 text-sm text-slate-900 outline-none transition-colors focus:border-slate-900 focus:bg-white"
          />
        </label>
        <button
          type="submit"
          :disabled="loading"
          class="inline-flex h-11 items-center justify-center gap-2 rounded-full bg-slate-900 px-7 text-sm font-semibold text-white transition-colors hover:bg-slate-800 disabled:opacity-50"
        >
          {{ loading ? '搜索中…' : '搜索' }}
        </button>
      </form>
      <div class="mt-3 flex flex-wrap items-center gap-2">
        <span class="text-xs text-slate-400">大家都在搜：</span>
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
        <div class="space-y-5 rounded-2xl border border-slate-200/80 bg-white p-5">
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
            <p class="text-xs font-semibold text-slate-700">购买方式</p>
            <label class="flex items-center gap-2 text-xs text-slate-600">
              <input v-model="selectedChannels.auction" type="checkbox" class="rounded border-slate-300" /> 实时拍卖
            </label>
            <label class="flex items-center gap-2 text-xs text-slate-600">
              <input v-model="selectedChannels.seckill" type="checkbox" class="rounded border-slate-300" /> 24h 限时秒杀
            </label>
            <label class="flex items-center gap-2 text-xs text-slate-600">
              <input v-model="selectedChannels.shop" type="checkbox" class="rounded border-slate-300" /> 一口价商城
            </label>
          </div>

          <div class="space-y-2">
            <p class="text-xs font-semibold text-slate-700">分类</p>
            <select
              v-model="selectedCategory"
              class="w-full rounded-lg border border-slate-200 bg-slate-50 px-2.5 py-2 text-xs text-slate-800 outline-none focus:border-slate-900 focus:bg-white"
            >
              <option value="">全部分类</option>
              <option v-for="cat in CORE_CATEGORIES" :key="cat.code" :value="cat.code">
                {{ cat.label }}
              </option>
            </select>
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
                  { code: 'LIKE_NEW', label: '几乎全新' },
                  { code: 'GOOD', label: '成色良好' },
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
        </div>
      </aside>

      <section class="space-y-4 lg:col-span-9">
        <div class="flex items-center justify-between">
          <p class="text-xs text-slate-500">{{ resultHint }}</p>
          <span class="font-mono text-xs font-semibold text-slate-700 tabular-nums">共 {{ results.length }} 件</span>
        </div>

        <div v-if="loading" class="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
          <div v-for="n in 6" :key="n" class="h-72 animate-pulse rounded-2xl border border-slate-200 bg-white" />
        </div>

        <div v-else-if="results.length" class="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
          <LotCard v-for="lot in results" :key="lot.id" :lot="lot" compact />
        </div>

        <EmptyState
          v-else
          :title="error ? '搜索服务暂不可用' : '暂无符合条件的物品'"
          :description="error || '试试换个关键词，或重置左侧筛选条件。'"
          :action-text="selectedCategory || condition || minPrice || maxPrice ? '重置筛选' : ''"
          @action="resetFilters"
        />
      </section>
    </div>
  </div>
</template>
