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
 * 本地演示环境一键角色切换配置（仅用于面试/本地演示；管理员密码以环境引导配置为准）。
 */
export const DEMO_PERSONAS: DemoPersona[] = [
  {
    key: 'buyer',
    label: '演示买家',
    subtitle: '出价 · 秒杀 · AI 找物',
    phone: '13800000011',
    password: 'DemoUser123!',
    nickname: '买方演示',
    autoRegister: true,
    landing: '/auctions',
  },
  {
    key: 'seller',
    label: '演示卖家',
    subtitle: '发布 · 流拍处置 · AI 辅助改价',
    phone: '13800000022',
    password: 'DemoUser123!',
    nickname: '卖方演示',
    autoRegister: true,
    landing: '/assistant',
  },
  {
    key: 'admin',
    label: '运营管理员',
    subtitle: '审核 · 争议 · 知识库管理',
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
    await auth.login(persona.phone, persona.password, '', `演示-${persona.label}`)
  } catch (error) {
    if (persona.autoRegister && error instanceof ApiError && (error.status === 401 || error.status === 404)) {
      await auth.register(persona.phone, persona.password, persona.nickname)
      return
    }
    throw error
  }
}
