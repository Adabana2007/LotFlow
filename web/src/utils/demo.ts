import { ApiError } from '@/api/client'
import type { useAuthStore } from '@/stores/auth'

export interface DemoPersona {
  key: 'buyer' | 'seller' | 'admin'
  label: string
  subtitle: string
  phone: string
  password: string
  nickname: string
  autoRegister: boolean
  landing: string
}

/**
 * 体验账号快捷登录配置（收纳于登录页底部折叠区）
 */
export const DEMO_PERSONAS: DemoPersona[] = [
  {
    key: 'buyer',
    label: '买家账号 · 陈默',
    subtitle: '参拍 · 秒杀 · 商城直购',
    phone: '13800000011',
    password: 'DemoUser123!',
    nickname: '陈默',
    autoRegister: true,
    landing: '/',
  },
  {
    key: 'seller',
    label: '卖家账号 · 林晚',
    subtitle: '发布物品 · 拍卖与售价分析',
    phone: '13800000022',
    password: 'DemoUser123!',
    nickname: '林晚',
    autoRegister: true,
    landing: '/workspace',
  },
  {
    key: 'admin',
    label: '管理员账号',
    subtitle: '运营审核 · 售后与知识库',
    phone: '13900000001',
    password: 'Admin123456!',
    nickname: '平台管理员',
    autoRegister: false,
    landing: '/admin',
  },
]

export async function switchDemoPersona(
  auth: ReturnType<typeof useAuthStore>,
  persona: DemoPersona,
): Promise<void> {
  if (auth.isAuthenticated) {
    await auth.logout()
  }
  try {
    await auth.login(persona.phone, persona.password, '', `网页端-${persona.nickname}`)
  } catch (error) {
    if (persona.autoRegister && error instanceof ApiError && (error.status === 401 || error.status === 404)) {
      await auth.register(persona.phone, persona.password, persona.nickname)
      return
    }
    throw error
  }
}
