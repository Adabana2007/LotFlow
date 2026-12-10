<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Camera, KeyRound, Laptop, LogOut, Trash2, UserRound } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import StatusPill from '@/components/StatusPill.vue'
import { apiRequest, errorMessage } from '@/api/client'
import { readSession } from '@/api/session'
import { useAuthStore } from '@/stores/auth'
import type { UserSessionVO } from '@/types/api'
import { creditLevelText, formatFullDate } from '@/utils/format'
import { uploadAvatar } from '@/utils/upload'

const auth = useAuthStore()
const router = useRouter()
const saving = ref(false)
const uploadingAvatar = ref(false)
const sessionsLoading = ref(false)
const activeTab = ref<'profile' | 'security'>('profile')
const displayName = ref('')
const chatEnabled = ref(false)
const avatarVersion = ref(Date.now())
const fileInput = ref<HTMLInputElement | null>(null)
const sessions = ref<UserSessionVO[]>([])
const passwordVisible = ref(false)
const passwordForm = reactive({ currentPassword: '', newPassword: '', confirmPassword: '' })

const display = computed(() => auth.user)
const avatarUrl = computed(() => (display.value?.avatarUrl ? `${display.value.avatarUrl}?v=${avatarVersion.value}` : null))
const currentSessionId = computed(() => readSession()?.sessionId || '')

function syncUser(): void {
  displayName.value = auth.user?.displayName || ''
  chatEnabled.value = auth.user?.chatEnabled || false
}

async function saveProfile(): Promise<void> {
  if (saving.value || !displayName.value.trim()) return
  saving.value = true
  try {
    await apiRequest<void>('/users/me', { method: 'PATCH', body: JSON.stringify({ displayName: displayName.value.trim() }) })
    await auth.refreshUser()
    syncUser()
    ElMessage.success('个人资料已保存')
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    saving.value = false
  }
}

async function handleAvatar(event: Event): Promise<void> {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file || uploadingAvatar.value) return
  uploadingAvatar.value = true
  try {
    await uploadAvatar(file)
    await auth.refreshUser()
    avatarVersion.value = Date.now()
    ElMessage.success('头像已更新')
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    uploadingAvatar.value = false
  }
}

async function toggleChat(value: string | number | boolean): Promise<void> {
  const enabled = Boolean(value)
  saving.value = true
  try {
    await apiRequest<void>(`/users/me/chat-setting?enabled=${enabled}`, { method: 'PATCH' })
    await auth.refreshUser()
    ElMessage.success(enabled ? '已允许买家向你发送私信' : '已关闭新私信入口')
  } catch (error) {
    chatEnabled.value = !enabled
    ElMessage.error(errorMessage(error))
  } finally {
    saving.value = false
  }
}

async function loadSessions(): Promise<void> {
  sessionsLoading.value = true
  try {
    sessions.value = await apiRequest<UserSessionVO[]>(`/auth/sessions?currentSessionId=${encodeURIComponent(currentSessionId.value)}`)
  } catch {
    sessions.value = []
  } finally {
    sessionsLoading.value = false
  }
}

async function revokeSession(session: UserSessionVO): Promise<void> {
  if (session.current || saving.value) return
  saving.value = true
  try {
    await apiRequest<void>(`/auth/sessions/${encodeURIComponent(session.id)}`, { method: 'DELETE' })
    ElMessage.success(`已退出 ${session.deviceName}`)
    await loadSessions()
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    saving.value = false
  }
}

async function changePassword(): Promise<void> {
  if (saving.value) return
  if (passwordForm.newPassword.length < 8 || passwordForm.newPassword !== passwordForm.confirmPassword) {
    ElMessage.warning('新密码至少 8 位且两次输入需一致')
    return
  }
  saving.value = true
  try {
    await apiRequest<void>('/auth/password', {
      method: 'PUT',
      body: JSON.stringify({ currentPassword: passwordForm.currentPassword, newPassword: passwordForm.newPassword }),
    })
    passwordVisible.value = false
    ElMessage.success('密码已修改，请重新登录')
    await auth.logout()
    await router.push('/auth')
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    saving.value = false
  }
}

async function logout(): Promise<void> {
  await auth.logout()
  await router.push('/auth')
}

watch(activeTab, (tab) => {
  if (tab === 'security') void loadSessions()
})
watch(() => auth.user, syncUser, { immediate: true })
onMounted(loadSessions)
</script>

<template>
  <div class="space-y-6">
    <PageHeading title="账号设置" description="管理你的公开资料、登录密码与已登录设备。" />

    <div class="flex flex-wrap items-center justify-between gap-2">
      <div class="inline-flex rounded-xl border border-slate-200 bg-white p-1">
        <button
          type="button"
          class="inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 text-xs font-medium transition-colors"
          :class="activeTab === 'profile' ? 'bg-slate-900 text-white' : 'text-slate-600 hover:text-slate-900'"
          @click="activeTab = 'profile'"
        >
          <UserRound :size="13" /> 个人资料
        </button>
        <button
          type="button"
          class="inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 text-xs font-medium transition-colors"
          :class="activeTab === 'security' ? 'bg-slate-900 text-white' : 'text-slate-600 hover:text-slate-900'"
          @click="activeTab = 'security'"
        >
          <KeyRound :size="13" /> 账号安全
        </button>
      </div>
      <button
        type="button"
        class="inline-flex items-center gap-1.5 rounded-lg border border-red-200 px-3 py-1.5 text-xs font-medium text-red-600 hover:bg-red-50"
        @click="logout"
      >
        <LogOut :size="13" /> 退出登录
      </button>
    </div>

    <template v-if="activeTab === 'profile' && display">
      <section class="space-y-5 rounded-2xl border border-slate-200/80 bg-white p-6">
        <div class="flex items-center gap-4">
          <img v-if="avatarUrl" :src="avatarUrl" alt="头像" class="h-14 w-14 rounded-full border border-slate-200 object-cover" />
          <span v-else class="flex h-14 w-14 items-center justify-center rounded-full bg-slate-900 text-lg font-bold text-white">
            {{ display.displayName.slice(0, 1) }}
          </span>
          <div class="flex-1">
            <p class="text-sm font-bold text-slate-900">{{ display.displayName }}</p>
            <p class="text-xs text-slate-500">{{ creditLevelText(display.creditScore) }} · 信用分 {{ display.creditScore }}</p>
          </div>
          <button
            type="button"
            :disabled="uploadingAvatar"
            class="inline-flex items-center gap-1.5 rounded-full border border-slate-200 px-3.5 py-1.5 text-xs font-medium text-slate-700 hover:border-slate-900"
            @click="fileInput?.click()"
          >
            <Camera :size="14" /> {{ uploadingAvatar ? '上传中…' : '更换头像' }}
          </button>
          <input ref="fileInput" class="hidden" type="file" accept="image/jpeg,image/png,image/webp" @change="handleAvatar" />
        </div>

        <div class="grid gap-4 sm:grid-cols-2">
          <div>
            <label class="mb-1 block text-xs font-semibold text-slate-700">显示昵称</label>
            <input v-model="displayName" maxlength="80" class="w-full rounded-lg border border-slate-200 px-3 py-2 text-sm outline-none focus:border-slate-900" />
          </div>
          <div>
            <label class="mb-1 block text-xs font-semibold text-slate-700">手机号</label>
            <input :value="display.phone" disabled class="w-full rounded-lg border border-slate-200 bg-slate-50 px-3 py-2 font-mono text-sm text-slate-500" />
          </div>
        </div>
        <button type="button" :disabled="saving" class="rounded-full bg-slate-900 px-5 py-2 text-xs font-semibold text-white hover:bg-slate-800" @click="saveProfile">
          保存资料
        </button>

        <div class="flex items-center justify-between border-t border-slate-100 pt-4">
          <div>
            <p class="text-xs font-semibold text-slate-900">允许买家从商品页发起私信</p>
            <p class="text-[11px] text-slate-500">关闭后不影响已有订单的正常沟通。</p>
          </div>
          <el-switch v-model="chatEnabled" :disabled="saving" @change="toggleChat" />
        </div>
      </section>
    </template>

    <template v-else>
      <section class="rounded-2xl border border-slate-200/80 bg-white">
        <div class="flex items-center justify-between p-5">
          <div>
            <p class="text-sm font-bold text-slate-900">登录密码</p>
            <p class="text-xs text-slate-500">修改密码后，其他已登录设备需重新登录。</p>
          </div>
          <button
            type="button"
            class="rounded-full border border-slate-200 px-4 py-1.5 text-xs font-medium text-slate-700 hover:border-slate-900"
            @click="passwordVisible = true"
          >
            修改密码
          </button>
        </div>
      </section>

      <section class="rounded-2xl border border-slate-200/80 bg-white p-5">
        <h3 class="mb-3 text-sm font-bold text-slate-900">已登录设备</h3>
        <div v-if="sessionsLoading" class="h-16 animate-pulse rounded-lg bg-slate-100" />
        <div v-else class="divide-y divide-slate-100">
          <div v-for="s in sessions" :key="s.id" class="flex items-center justify-between py-3 text-xs">
            <div class="flex items-center gap-3">
              <Laptop :size="16" class="text-slate-500" />
              <div>
                <p class="font-semibold text-slate-900">{{ s.deviceName }}</p>
                <span class="font-mono text-[11px] text-slate-400">最近使用 {{ formatFullDate(s.lastUsedAt) }}</span>
              </div>
            </div>
            <StatusPill v-if="s.current" text="当前设备" tone="success" />
            <button v-else type="button" class="rounded-lg p-1.5 text-slate-400 hover:bg-red-50 hover:text-red-600" @click="revokeSession(s)">
              <Trash2 :size="15" />
            </button>
          </div>
        </div>
      </section>
    </template>

    <ElDialog v-model="passwordVisible" title="修改密码" width="440px">
      <div class="space-y-3">
        <input v-model="passwordForm.currentPassword" type="password" placeholder="当前密码" class="w-full rounded-lg border border-slate-200 px-3 py-2 text-sm" />
        <input v-model="passwordForm.newPassword" type="password" placeholder="新密码（至少 8 位）" class="w-full rounded-lg border border-slate-200 px-3 py-2 text-sm" />
        <input v-model="passwordForm.confirmPassword" type="password" placeholder="确认新密码" class="w-full rounded-lg border border-slate-200 px-3 py-2 text-sm" />
      </div>
      <template #footer>
        <button type="button" class="mr-2 rounded-lg border border-slate-200 px-4 py-2 text-xs" @click="passwordVisible = false">取消</button>
        <button type="button" :disabled="saving" class="rounded-lg bg-slate-900 px-4 py-2 text-xs font-semibold text-white" @click="changePassword">确认修改</button>
      </template>
    </ElDialog>
  </div>
</template>
