<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowRight, ChevronDown, Eye, EyeOff, ShieldCheck, Store, UserRound } from 'lucide-vue-next'
import BrandMark from '@/components/BrandMark.vue'
import { ApiError, errorMessage } from '@/api/client'
import { useAuthStore } from '@/stores/auth'
import { DEMO_PERSONAS, switchDemoPersona, type DemoPersona } from '@/utils/demo'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const mode = ref<'login' | 'register'>('login')
const showPassword = ref(false)
const submitting = ref(false)
const switchingDemo = ref<string | null>(null)
const form = reactive({ phone: '', password: '', nickname: '', otpCode: '' })
const twoFactorRequired = ref(false)
const formTitle = computed(() => (mode.value === 'login' ? '欢迎回来' : '注册 LotFlow 账号'))

async function submit(): Promise<void> {
  if (submitting.value) return
  if (!/^1[3-9]\d{9}$/.test(form.phone)) {
    ElMessage.warning('请输入 11 位中国大陆手机号')
    return
  }
  if (form.password.length < 8) {
    ElMessage.warning('密码至少 8 位')
    return
  }
  if (mode.value === 'login' && twoFactorRequired.value && !/^\d{6}$/.test(form.otpCode)) {
    ElMessage.warning('请输入 6 位动态验证码')
    return
  }
  submitting.value = true
  try {
    if (mode.value === 'login') {
      await auth.login(form.phone, form.password, form.otpCode)
    } else {
      await auth.register(form.phone, form.password, form.nickname.trim() || `用户${form.phone.slice(-4)}`)
    }
    ElMessage.success(mode.value === 'login' ? '登录成功' : '注册并登录成功')
    const redirect = String(route.query.redirect || '/')
    await router.push(redirect)
  } catch (error) {
    if (mode.value === 'login' && error instanceof ApiError && error.problem.code === 'TWO_FACTOR_REQUIRED') {
      twoFactorRequired.value = true
      ElMessage.info('请输入身份验证器中的 6 位动态验证码')
      return
    }
    ElMessage.error(errorMessage(error))
  } finally {
    submitting.value = false
  }
}

async function loginDemo(persona: DemoPersona): Promise<void> {
  if (switchingDemo.value) return
  switchingDemo.value = persona.key
  try {
    await switchDemoPersona(auth, persona)
    ElMessage.success(`已登录：${auth.displayName}`)
    const redirect = String(route.query.redirect || persona.landing)
    await router.push(redirect)
  } catch (error) {
    ElMessage.error(errorMessage(error))
  } finally {
    switchingDemo.value = null
  }
}
</script>

<template>
  <div class="flex min-h-screen flex-col justify-center bg-[#F8F9FA] px-4 py-12">
    <div class="mx-auto w-full max-w-md">
      <div class="mb-6 flex items-center justify-between">
        <BrandMark />
        <RouterLink to="/" class="text-xs font-medium text-slate-500 transition-colors hover:text-slate-900">
          返回首页
        </RouterLink>
      </div>

      <div class="rounded-2xl border border-slate-200/90 bg-white p-7 shadow-xs">
        <h1 class="text-xl font-bold tracking-tight text-slate-900">{{ formTitle }}</h1>
        <p class="mt-1 text-xs leading-relaxed text-slate-500">
          {{ mode === 'login' ? '登录参与实时拍卖、限时秒杀、一口价直购或发布出售你的物品。' : '注册即可参与竞拍抢购，或发布物品卖出更高价值。' }}
        </p>

        <div class="mt-5 grid grid-cols-2 rounded-xl bg-slate-100 p-1">
          <button
            type="button"
            class="rounded-lg py-1.5 text-xs font-semibold transition-colors"
            :class="mode === 'login' ? 'bg-white text-slate-900 shadow-2xs' : 'text-slate-500 hover:text-slate-800'"
            @click="mode = 'login'"
          >
            账号登录
          </button>
          <button
            type="button"
            class="rounded-lg py-1.5 text-xs font-semibold transition-colors"
            :class="mode === 'register' ? 'bg-white text-slate-900 shadow-2xs' : 'text-slate-500 hover:text-slate-800'"
            @click="mode = 'register'"
          >
            新用户注册
          </button>
        </div>

        <form class="mt-5 space-y-4" @submit.prevent="submit">
          <div>
            <label class="mb-1.5 block text-xs font-medium text-slate-700" for="auth-phone">手机号</label>
            <input
              id="auth-phone"
              v-model="form.phone"
              autocomplete="tel"
              inputmode="numeric"
              placeholder="请输入 11 位手机号"
              class="w-full rounded-xl border border-slate-200 bg-white px-3.5 py-2.5 text-sm text-slate-900 outline-none transition-colors focus:border-slate-900"
            />
          </div>

          <div v-if="mode === 'register'">
            <label class="mb-1.5 block text-xs font-medium text-slate-700" for="auth-nickname">昵称</label>
            <input
              id="auth-nickname"
              v-model="form.nickname"
              autocomplete="nickname"
              maxlength="80"
              placeholder="对外展示昵称"
              class="w-full rounded-xl border border-slate-200 bg-white px-3.5 py-2.5 text-sm text-slate-900 outline-none transition-colors focus:border-slate-900"
            />
          </div>

          <div>
            <label class="mb-1.5 block text-xs font-medium text-slate-700" for="auth-password">密码</label>
            <div class="relative">
              <input
                id="auth-password"
                v-model="form.password"
                :type="showPassword ? 'text' : 'password'"
                autocomplete="current-password"
                placeholder="至少 8 位字符"
                class="w-full rounded-xl border border-slate-200 bg-white py-2.5 pr-10 pl-3.5 text-sm text-slate-900 outline-none transition-colors focus:border-slate-900"
              />
              <button
                type="button"
                class="absolute top-1/2 right-2.5 -translate-y-1/2 p-1 text-slate-400 hover:text-slate-700"
                aria-label="切换密码显示"
                @click="showPassword = !showPassword"
              >
                <EyeOff v-if="showPassword" :size="16" />
                <Eye v-else :size="16" />
              </button>
            </div>
          </div>

          <div v-if="mode === 'login' && twoFactorRequired">
            <label class="mb-1.5 block text-xs font-medium text-slate-700" for="auth-otp">动态验证码</label>
            <input
              id="auth-otp"
              v-model="form.otpCode"
              autocomplete="one-time-code"
              inputmode="numeric"
              maxlength="6"
              placeholder="身份验证器 6 位数字"
              class="w-full rounded-xl border border-slate-200 bg-white px-3.5 py-2.5 font-mono text-sm text-slate-900 outline-none transition-colors focus:border-slate-900"
            />
          </div>

          <button
            type="submit"
            :disabled="submitting"
            class="flex w-full items-center justify-center gap-2 rounded-xl bg-slate-900 py-2.5 text-sm font-semibold text-white transition-colors hover:bg-slate-800 disabled:opacity-50"
          >
            {{ submitting ? '请稍候…' : mode === 'login' ? '立即登录' : '注册并登录' }}
            <ArrowRight :size="15" />
          </button>
        </form>
      </div>

      <!-- 折叠的体验账号入口，保持主登录界面简洁真实 -->
      <details class="group mt-4 rounded-xl border border-slate-200/70 bg-white/80 px-4 py-3 text-xs">
        <summary class="flex cursor-pointer list-none items-center justify-between font-medium text-slate-500 hover:text-slate-900">
          <span>体验账号快捷登录</span>
          <ChevronDown :size="14" class="text-slate-400 transition-transform group-open:rotate-180" />
        </summary>
        <div class="mt-3 grid grid-cols-3 gap-2">
          <button
            v-for="persona in DEMO_PERSONAS"
            :key="persona.key"
            type="button"
            :disabled="Boolean(switchingDemo)"
            class="flex flex-col items-center rounded-xl border border-slate-200 bg-slate-50/80 px-2 py-2.5 text-center transition-colors hover:border-slate-900 hover:bg-white disabled:opacity-50"
            @click="loginDemo(persona)"
          >
            <ShieldCheck v-if="persona.key === 'admin'" :size="15" class="text-slate-700" />
            <Store v-else-if="persona.key === 'seller'" :size="15" class="text-slate-700" />
            <UserRound v-else :size="15" class="text-slate-700" />
            <span class="mt-1.5 text-[11px] font-semibold text-slate-900">{{ persona.label }}</span>
            <span class="mt-0.5 text-[10px] text-slate-500">
              {{ switchingDemo === persona.key ? '登录中…' : '一键登录' }}
            </span>
          </button>
        </div>
      </details>
    </div>
  </div>
</template>
