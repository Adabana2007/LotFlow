<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Bell, Camera, Check, Copy, KeyRound, Laptop, LogOut, Trash2, UserRound } from 'lucide-vue-next'
import PageHeading from '@/components/PageHeading.vue'
import StatusPill from '@/components/StatusPill.vue'
import { apiRequest, errorMessage } from '@/api/client'
import { readSession } from '@/api/session'
import { useAuthStore } from '@/stores/auth'
import type { TotpSetupVO, UserSessionVO } from '@/types/api'
import { formatFullDate } from '@/utils/format'
import { uploadAvatar } from '@/utils/upload'

const auth = useAuthStore()
const router = useRouter()
const saving = ref(false)
const uploadingAvatar = ref(false)
const sessionsLoading = ref(false)
const activeTab = ref<'profile' | 'security' | 'notifications'>('profile')
const displayName = ref('')
const chatEnabled = ref(false)
const avatarVersion = ref(Date.now())
const fileInput = ref<HTMLInputElement | null>(null)
const sessions = ref<UserSessionVO[]>([])
const passwordVisible = ref(false)
const setupVisible = ref(false)
const disableVisible = ref(false)
const totpSetup = ref<TotpSetupVO | null>(null)
const passwordForm = reactive({ currentPassword: '', newPassword: '', confirmPassword: '' })
const totpCode = ref('')
const disableForm = reactive({ password: '', code: '' })
const notifications = reactive({ auctionEnding: true, orderPayment: true, messages: true })

const display = computed(() => auth.user)
const avatarUrl = computed(() => (display.value?.avatarUrl ? `${display.value.avatarUrl}?v=${avatarVersion.value}` : null))
const currentSessionId = computed(() => readSession()?.sessionId || '')

function syncUser(): void {
  displayName.value = auth.user?.displayName || ''
  chatEnabled.value = auth.user?.chatEnabled || false
  notifications.auctionEnding = auth.user?.notifyAuctionEnding ?? true
  notifications.orderPayment = auth.user?.notifyOrderPayment ?? true
  notifications.messages = auth.user?.notifyMessages ?? true
}

async function saveProfile(): Promise<void> {
  if (saving.value || !displayName.value.trim()) return
  saving.value = true
  try {
    await apiRequest<void>('/users/me', { method: 'PATCH', body: JSON.stringify({ displayName: displayName.value.trim() }) })
    await auth.refreshUser()
    syncUser()
    ElMessage.success('公开资料已保存')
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
    ElMessage.success(enabled ? '已允许发起新会话' : '已关闭新会话入口')
  } catch (error) {
    chatEnabled.value = !enabled
    ElMessage.error(errorMessage(error))
  } finally {
    saving.value = false
  }
}

async function saveNotifications(): Promise<void> {
  if (saving.value) return
  saving.value = true
  try {
    await apiRequest<void>('/users/me/notifications', { method: 'PUT', body: JSON.stringify(notifications) })
    await auth.refreshUser()
    syncUser()
    ElMessage.success('通知偏好已保存')
  } catch (error) {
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

async function beginTwoFactor(): Promise<void> {
  saving.value = true
  try {
    totpSetup.value = await apiRequest<TotpSetupVO>('/users/me/two-factor/setups', { method: 'POST' })
    totpCode.value = ''
    setupVisible.value = true
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    saving.value = false
  }
}

async function copySecret(): Promise<void> {
  if (!totpSetup.value) return
  try {
    await navigator.clipboard.writeText(totpSetup.value.secret)
    ElMessage.success('密钥已复制')
  } catch {
    ElMessage.warning('请手动复制密钥')
  }
}

async function confirmTwoFactor(): Promise<void> {
  if (!/^\d{6}$/.test(totpCode.value)) {
    ElMessage.warning('请输入 6 位动态验证码')
    return
  }
  saving.value = true
  try {
    await apiRequest<void>('/users/me/two-factor/confirmations', { method: 'POST', body: JSON.stringify({ code: totpCode.value }) })
    await auth.refreshUser()
    setupVisible.value = false
    ElMessage.success('二次验证已启用')
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    saving.value = false
  }
}

async function disableTwoFactor(): Promise<void> {
  if (!disableForm.password || !/^\d{6}$/.test(disableForm.code)) {
    ElMessage.warning('请输入密码和 6 位验证码')
    return
  }
  saving.value = true
  try {
    await apiRequest<void>('/users/me/two-factor/disable', { method: 'POST', body: JSON.stringify(disableForm) })
    await auth.refreshUser()
    disableVisible.value = false
    ElMessage.success('二次验证已关闭')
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
    <PageHeading eyebrow="SETTINGS" title="账号设置" description="管理个人资料、登录密码、双重验证、设备会话与通知偏好。">
      <template #actions>
        <StatusPill :text="display?.twoFactorEnabled ? '双重验证已启用' : '建议开启双重验证'" :tone="display?.twoFactorEnabled ? 'success' : 'warning'" />
      </template>
    </PageHeading>

    <div class="flex flex-wrap items-center justify-between gap-2">
      <div class="inline-flex rounded-xl border border-slate-200 bg-white p-1">
        <button type="button" class="inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 text-xs font-medium" :class="activeTab === 'profile' ? 'bg-slate-900 text-white' : 'text-slate-600'" @click="activeTab = 'profile'">
          <UserRound :size="13" /> 资料与隐私
        </button>
        <button type="button" class="inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 text-xs font-medium" :class="activeTab === 'security' ? 'bg-slate-900 text-white' : 'text-slate-600'" @click="activeTab = 'security'">
          <KeyRound :size="13" /> 安全与会话
        </button>
        <button type="button" class="inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 text-xs font-medium" :class="activeTab === 'notifications' ? 'bg-slate-900 text-white' : 'text-slate-600'" @click="activeTab = 'notifications'">
          <Bell :size="13" /> 通知偏好
        </button>
      </div>
      <button type="button" class="inline-flex items-center gap-1.5 rounded-lg border border-red-200 px-3 py-1.5 text-xs font-medium text-red-600 hover:bg-red-50" @click="logout">
        <LogOut :size="13" /> 退出登录
      </button>
    </div>

    <template v-if="activeTab === 'profile' && display">
      <section class="space-y-5 rounded-xl border border-slate-200/80 bg-white p-6">
        <div class="flex items-center gap-4">
          <img v-if="avatarUrl" :src="avatarUrl" alt="头像" class="h-14 w-14 rounded-full border border-slate-200 object-cover" />
          <span v-else class="flex h-14 w-14 items-center justify-center rounded-full bg-slate-900 text-lg font-bold text-white">{{ display.displayName.slice(0, 1) }}</span>
          <div class="flex-1">
            <p class="text-sm font-bold text-slate-900">{{ display.displayName }}</p>
            <p class="font-mono text-xs text-slate-500">UID {{ display.id }} · 信用分 {{ display.creditScore }}</p>
          </div>
          <button type="button" :disabled="uploadingAvatar" class="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 px-3 py-1.5 text-xs font-medium text-slate-700 hover:border-slate-900" @click="fileInput?.click()">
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
        <button type="button" :disabled="saving" class="rounded-lg bg-slate-900 px-4 py-2 text-xs font-semibold text-white hover:bg-slate-800" @click="saveProfile">
          保存资料
        </button>

        <div class="flex items-center justify-between border-t border-slate-100 pt-4">
          <div>
            <p class="text-xs font-semibold text-slate-900">允许买家从商品发起新会话</p>
            <p class="text-[11px] text-slate-500">关闭后不影响已有订单履约沟通。</p>
          </div>
          <el-switch v-model="chatEnabled" :disabled="saving" @change="toggleChat" />
        </div>
      </section>
    </template>

    <template v-else-if="activeTab === 'security'">
      <section class="divide-y divide-slate-100 rounded-xl border border-slate-200/80 bg-white">
        <div class="flex items-center justify-between p-5">
          <div>
            <p class="text-sm font-bold text-slate-900">登录密码</p>
            <p class="text-xs text-slate-500">修改密码后，其他已登录设备需重新登录。</p>
          </div>
          <button type="button" class="rounded-lg border border-slate-200 px-3.5 py-1.5 text-xs font-medium text-slate-700 hover:border-slate-900" @click="passwordVisible = true">修改密码</button>
        </div>
        <div class="flex items-center justify-between p-5">
          <div>
            <p class="text-sm font-bold text-slate-900">双重验证（身份验证器）</p>
            <p class="text-xs text-slate-500">{{ display?.twoFactorEnabled ? '已启用登录动态码保护' : '为账户增加 6 位动态验证码保护' }}</p>
          </div>
          <button v-if="!display?.twoFactorEnabled" type="button" class="rounded-lg bg-slate-900 px-3.5 py-1.5 text-xs font-semibold text-white" @click="beginTwoFactor">启用双重验证</button>
          <button v-else type="button" class="rounded-lg border border-slate-200 px-3.5 py-1.5 text-xs font-medium text-slate-700" @click="disableVisible = true">关闭双重验证</button>
        </div>
      </section>

      <section class="rounded-xl border border-slate-200/80 bg-white p-5">
        <h3 class="mb-3 text-sm font-bold text-slate-900">活跃设备会话</h3>
        <div class="divide-y divide-slate-100">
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

    <section v-else class="space-y-4 rounded-xl border border-slate-200/80 bg-white p-6">
      <div class="flex items-center justify-between"><div><p class="text-xs font-semibold text-slate-900">拍卖即将结束提醒</p><p class="text-[11px] text-slate-500">仅针对参与出价的拍品</p></div><el-switch v-model="notifications.auctionEnding" /></div>
      <div class="flex items-center justify-between"><div><p class="text-xs font-semibold text-slate-900">订单付款提醒</p><p class="text-[11px] text-slate-500">临近付款截止时间时提示</p></div><el-switch v-model="notifications.orderPayment" /></div>
      <div class="flex items-center justify-between"><div><p class="text-xs font-semibold text-slate-900">新消息提醒</p><p class="text-[11px] text-slate-500">收到买卖家站内消息时提示</p></div><el-switch v-model="notifications.messages" /></div>
      <button type="button" :disabled="saving" class="rounded-lg bg-slate-900 px-4 py-2 text-xs font-semibold text-white" @click="saveNotifications">保存偏好</button>
    </section>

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

    <ElDialog v-model="setupVisible" title="设置双重验证" width="480px">
      <div v-if="totpSetup" class="space-y-3 text-xs">
        <div class="flex items-center justify-between rounded-lg bg-slate-100 px-3 py-2 font-mono">
          <span class="truncate font-bold text-slate-900">{{ totpSetup.secret }}</span>
          <button type="button" class="text-slate-600 hover:text-slate-900" @click="copySecret"><Copy :size="14" /></button>
        </div>
        <textarea :value="totpSetup.otpauthUri" rows="2" readonly class="w-full rounded-lg border border-slate-200 bg-slate-50 p-2 font-mono text-[11px]" />
        <input v-model="totpCode" maxlength="6" placeholder="输入验证器显示的 6 位数字" class="w-full rounded-lg border border-slate-300 px-3 py-2 font-mono text-sm" />
      </div>
      <template #footer>
        <button type="button" class="mr-2 rounded-lg border border-slate-200 px-4 py-2 text-xs" @click="setupVisible = false">取消</button>
        <button type="button" :disabled="saving" class="inline-flex items-center gap-1 rounded-lg bg-slate-900 px-4 py-2 text-xs font-semibold text-white" @click="confirmTwoFactor"><Check :size="13" />确认启用</button>
      </template>
    </ElDialog>

    <ElDialog v-model="disableVisible" title="关闭二次验证" width="440px">
      <div class="space-y-3">
        <input v-model="disableForm.password" type="password" placeholder="当前登录密码" class="w-full rounded-lg border border-slate-200 px-3 py-2 text-sm" />
        <input v-model="disableForm.code" maxlength="6" placeholder="6 位动态验证码" class="w-full rounded-lg border border-slate-200 px-3 py-2 font-mono text-sm" />
      </div>
      <template #footer>
        <button type="button" class="mr-2 rounded-lg border border-slate-200 px-4 py-2 text-xs" @click="disableVisible = false">取消</button>
        <button type="button" :disabled="saving" class="rounded-lg bg-red-600 px-4 py-2 text-xs font-semibold text-white" @click="disableTwoFactor">确认关闭</button>
      </template>
    </ElDialog>
  </div>
</template>
