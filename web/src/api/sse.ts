import { fetchEventSource } from '@microsoft/fetch-event-source'
import { clearSession, readSession, writeSession } from '@/api/session'
import type { TokenResponse } from '@/api/client'
import type { AiApprovalPending, AiCitationItem, AiTraceStep } from '@/types/api'

export interface AssistantStreamMeta {
  model?: string
  promptTokens?: number | null
  completionTokens?: number | null
  latencyMs?: number | null
  promptVersion?: string
  traceId?: string
  cacheHit?: boolean
}

export interface AssistantStreamDone {
  status: 'completed' | 'awaiting_approval'
  threadId: string
  intent?: string | null
  meta?: AssistantStreamMeta
}

export interface AssistantStreamHandlers {
  onRoute?: (payload: { intent: string; threadId: string }) => void
  onStep?: (step: AiTraceStep) => void
  onToken?: (delta: string) => void
  onCitation?: (items: AiCitationItem[]) => void
  onInterrupt?: (pending: AiApprovalPending) => void
  onDone?: (done: AssistantStreamDone) => void
  onError?: (message: string) => void
}

async function tryRefreshToken(): Promise<boolean> {
  const session = readSession()
  if (!session?.refreshToken) return false
  try {
    const res = await fetch('/api/v1/auth/tokens/refresh', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ refreshToken: session.refreshToken }),
    })
    if (!res.ok) {
      clearSession()
      return false
    }
    const tokens = (await res.json()) as TokenResponse
    writeSession({ ...tokens, sessionId: tokens.sessionId || session.sessionId })
    return true
  } catch {
    return false
  }
}

class FatalStreamError extends Error {}
class UnauthorizedStreamError extends Error {}

/**
 * 基于 @microsoft/fetch-event-source 的标准 POST SSE 流式客户端：
 * - 自动携带 Bearer JWT，并在 401 时刷新一次 Token 重试
 * - 支持 AbortSignal 主动中断生成（触发后端 SseEmitter dispose + 上游图止损）
 * - 解析后端透传的 6 类事件：route / step / token / citation / interrupt / done / error
 */
export async function streamAssistantQuestion(
  params: { question: string; threadId?: string | null },
  handlers: AssistantStreamHandlers,
  signal: AbortSignal,
  retried = false,
): Promise<void> {
  const session = readSession()
  const headers: Record<string, string> = {
    'Content-Type': 'application/json',
    Accept: 'text/event-stream',
  }
  if (session?.accessToken) {
    headers.Authorization = `Bearer ${session.accessToken}`
  }

  let finished = false

  try {
    await fetchEventSource('/api/v1/ai/assistant/stream', {
      method: 'POST',
      headers,
      body: JSON.stringify({
        question: params.question,
        threadId: params.threadId || null,
      }),
      signal,
      openWhenHidden: true,
      async onopen(response) {
        if (response.status === 401 && !retried) {
          throw new UnauthorizedStreamError('unauthorized')
        }
        if (!response.ok) {
          let detail = `流式请求失败 (${response.status})`
          try {
            const problem = (await response.json()) as { detail?: string; title?: string }
            detail = problem.detail || problem.title || detail
          } catch {
            // Keep HTTP status fallback.
          }
          throw new FatalStreamError(detail)
        }
      },
      onmessage(event) {
        if (!event.data || event.event === 'ping') return
        let payload: Record<string, unknown>
        try {
          payload = JSON.parse(event.data) as Record<string, unknown>
        } catch {
          return
        }
        switch (event.event) {
          case 'route':
            handlers.onRoute?.({
              intent: String(payload.intent || ''),
              threadId: String(payload.threadId || ''),
            })
            break
          case 'step':
            handlers.onStep?.({
              node: String(payload.node || ''),
              label: String(payload.label || ''),
              detail: payload.detail ? String(payload.detail) : undefined,
            })
            break
          case 'token':
            if (typeof payload.delta === 'string' && payload.delta.length > 0) {
              handlers.onToken?.(payload.delta)
            }
            break
          case 'citation':
            if (Array.isArray(payload.items)) {
              handlers.onCitation?.(payload.items as AiCitationItem[])
            }
            break
          case 'interrupt':
            handlers.onInterrupt?.({
              ...(payload as unknown as AiApprovalPending),
              status: 'PENDING',
            })
            break
          case 'done':
            finished = true
            handlers.onDone?.(payload as unknown as AssistantStreamDone)
            break
          case 'error':
            finished = true
            handlers.onError?.(String(payload.message || '助手响应异常'))
            break
          default:
            break
        }
      },
      onclose() {
        if (!finished && !signal.aborted) {
          throw new FatalStreamError('连接提前关闭，请重试')
        }
      },
      onerror(err) {
        // 禁止 fetch-event-source 自动重试非 401 错误，避免重复提交同一提问
        throw err
      },
    })
  } catch (err) {
    if (signal.aborted) return
    if (err instanceof UnauthorizedStreamError && !retried) {
      const ok = await tryRefreshToken()
      if (ok) {
        await streamAssistantQuestion(params, handlers, signal, true)
        return
      }
      handlers.onError?.('登录状态已失效，请重新登录')
      return
    }
    const message = err instanceof Error ? err.message : '流式连接异常，请稍后重试'
    handlers.onError?.(message)
  }
}
