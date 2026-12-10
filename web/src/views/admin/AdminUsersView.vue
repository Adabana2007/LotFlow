<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Search } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import StatusPill from '@/components/StatusPill.vue'
import EmptyState from '@/components/EmptyState.vue'
import { apiRequest, errorMessage } from '@/api/client'
import type { AdminUserVO, CursorPage } from '@/types/api'
import { statusText } from '@/utils/format'

const loading = ref(true)
const loadError = ref('')
const users = ref<AdminUserVO[]>([])
const search = ref('')
const statusFilter = ref('全部')
const adjustmentVisible = ref(false)
const selectedUser = ref<AdminUserVO | null>(null)
const submitting = ref(false)
const adjustment = reactive({ changeValue: -5, reason: '' })

const visible = computed(() =>
  users.value.filter(
    (u) =>
      `${u.id}${u.phone}${u.displayName}`.includes(search.value.trim()) &&
      (statusFilter.value === '全部' || statusText(u.status) === statusFilter.value),
  ),
)

async function load(): Promise<void> {
  loading.value = true
  loadError.value = ''
  try {
    const page = await apiRequest<CursorPage<AdminUserVO>>('/admin/users?limit=50')
    users.value = page.items
  } catch (error) {
    loadError.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

function openAdjustment(user: AdminUserVO): void {
  selectedUser.value = user
  adjustment.changeValue = -5
  adjustment.reason = ''
  adjustmentVisible.value = true
}

async function adjustCredit(): Promise<void> {
  if (!selectedUser.value || !adjustment.reason.trim() || submitting.value) {
    ElMessage.warning('请填写信用调整理由')
    return
  }
  submitting.value = true
  try {
    await apiRequest<void>(`/admin/users/${selectedUser.value.id}/credit-adjustments`, {
      method: 'POST',
      body: JSON.stringify({ changeValue: adjustment.changeValue, reason: adjustment.reason.trim() }),
    })
    ElMessage.success('信用调整已写入审计日志')
    adjustmentVisible.value = false
    await load()
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    submitting.value = false
  }
}

async function changeStatus(user: AdminUserVO, status: 'ACTIVE' | 'RESTRICTED' | 'DISABLED'): Promise<void> {
  try {
    await apiRequest<void>(`/admin/users/${user.id}/status`, {
      method: 'POST',
      body: JSON.stringify({ status, reason: `管理员人工调整：${statusText(user.status)} → ${statusText(status)}` }),
    })
    ElMessage.success('账号状态已更新')
    await load()
  } catch (error) {
    ElMessage.error(errorMessage(error))
  }
}

onMounted(load)
</script>

<template>
  <div class="space-y-5">
    <PageHeading eyebrow="USERS & CREDIT" title="用户与信用治理" description="账号状态变更与信用分调整均由管理员人工提交并记录审计日志。">
      <template #actions><StatusPill text="人工处置" tone="warning" /></template>
    </PageHeading>

    <div class="flex flex-wrap items-center justify-between gap-3">
      <div class="flex gap-1.5">
        <button
          v-for="item in ['全部', '正常', '已限制', '已停用']"
          :key="item"
          type="button"
          class="rounded-full px-3 py-1 text-xs font-medium"
          :class="statusFilter === item ? 'bg-slate-900 text-white' : 'border border-slate-200 bg-white text-slate-600'"
          @click="statusFilter = item"
        >
          {{ item }}
        </button>
      </div>
      <label class="relative">
        <Search :size="14" class="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-slate-400" />
        <input v-model="search" placeholder="搜索昵称、手机号或 UID" class="h-8 w-52 rounded-lg border border-slate-200 bg-white pr-3 pl-8 text-xs outline-none focus:border-slate-900" />
      </label>
    </div>

    <div class="overflow-hidden rounded-xl border border-slate-200/80 bg-white">
      <div class="overflow-x-auto">
        <table class="w-full text-left text-xs">
          <thead class="border-b border-slate-100 bg-slate-50 text-slate-500">
            <tr>
              <th class="px-4 py-3 font-medium">用户</th>
              <th class="px-4 py-3 font-medium">状态</th>
              <th class="px-4 py-3 font-medium">信用分</th>
              <th class="px-4 py-3 font-medium">已完成审核</th>
              <th class="px-4 py-3 text-right font-medium">操作</th>
            </tr>
          </thead>
          <tbody class="divide-y divide-slate-100">
            <tr v-for="user in visible" :key="user.id" class="hover:bg-slate-50">
              <td class="px-4 py-3">
                <p class="font-semibold text-slate-900">{{ user.displayName }}</p>
                <span class="font-mono text-[11px] text-slate-400">{{ user.phone }} · #{{ user.id }}</span>
              </td>
              <td class="px-4 py-3">
                <StatusPill :text="statusText(user.status)" :tone="user.status === 'ACTIVE' ? 'success' : user.status === 'RESTRICTED' ? 'warning' : 'danger'" />
              </td>
              <td class="px-4 py-3 font-mono font-bold tabular-nums" :class="user.creditScore < 80 ? 'text-red-600' : 'text-slate-900'">
                {{ user.creditScore }}
              </td>
              <td class="px-4 py-3 font-mono text-slate-600">{{ user.completedReviewCount }}</td>
              <td class="px-4 py-3 text-right">
                <div class="inline-flex gap-1.5">
                  <button type="button" class="rounded-lg border border-slate-200 px-2.5 py-1 text-xs font-medium text-slate-700 hover:border-slate-900" @click="openAdjustment(user)">调信用</button>
                  <button v-if="user.status === 'ACTIVE'" type="button" class="rounded-lg border border-amber-200 px-2.5 py-1 text-xs font-medium text-amber-800 hover:bg-amber-50" @click="changeStatus(user, 'RESTRICTED')">限制</button>
                  <button v-else type="button" class="rounded-lg border border-emerald-200 px-2.5 py-1 text-xs font-medium text-emerald-700 hover:bg-emerald-50" @click="changeStatus(user, 'ACTIVE')">恢复</button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <EmptyState v-if="!visible.length && !loading" title="暂无匹配用户" :description="loadError || '调整筛选后再试。'" />
    </div>

    <ElDialog v-model="adjustmentVisible" title="人工调整信用分" width="440px">
      <div class="space-y-3 text-xs">
        <p class="text-slate-600">目标用户：<strong>{{ selectedUser?.displayName }}</strong>（当前 {{ selectedUser?.creditScore }} 分）</p>
        <div>
          <label class="mb-1 block font-semibold text-slate-700">调整值（-100 ~ +100）</label>
          <input v-model.number="adjustment.changeValue" type="number" min="-100" max="100" class="w-full rounded-lg border border-slate-200 px-3 py-2 font-mono text-sm" />
        </div>
        <div>
          <label class="mb-1 block font-semibold text-slate-700">调整理由</label>
          <textarea v-model="adjustment.reason" rows="3" maxlength="500" placeholder="写入信用流水与审计日志" class="w-full rounded-lg border border-slate-200 p-3 text-xs" />
        </div>
      </div>
      <template #footer>
        <button type="button" class="mr-2 rounded-lg border border-slate-200 px-4 py-2 text-xs" @click="adjustmentVisible = false">取消</button>
        <button type="button" :disabled="submitting" class="rounded-lg bg-red-600 px-4 py-2 text-xs font-semibold text-white" @click="adjustCredit">确认调整</button>
      </template>
    </ElDialog>
  </div>
</template>
