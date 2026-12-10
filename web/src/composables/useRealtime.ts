import { onBeforeUnmount, ref } from 'vue'
import { Client, type IMessage, type StompSubscription } from '@stomp/stompjs'
import { apiRequest } from '@/api/client'

interface RealtimeTicketVO {
  ticket: string
  expiresAt: string
}

export interface RealtimeEnvelope<T = unknown> {
  type: string
  resourceId: string
  sequence?: number
  occurredAt?: string
  data: T
}

interface TopicListener {
  topic: string
  handler: (envelope: RealtimeEnvelope) => void
}

/**
 * 统一 STOMP over WebSocket 实时订阅 Hook（复用于实时竞拍室 `/topic/auctions/{id}` 与买卖家聊天 `/topic/conversations/{id}`）。
 * 每次连接前申请一次性短期 ticket（避免将长效 JWT 暴露在 WS Query URL 中）。
 */
export function useRealtime(options?: {
  onConnect?: () => void
  onError?: (message: string) => void
}) {
  const connected = ref(false)
  const connecting = ref(false)
  const lastError = ref('')

  let client: Client | null = null
  const listeners = new Map<string, TopicListener>()
  const activeSubs = new Map<string, StompSubscription>()

  function attachTopic(topic: string, listener: TopicListener): void {
    if (!client?.connected || activeSubs.has(topic)) return
    const sub = client.subscribe(topic, (frame: IMessage) => {
      try {
        const parsed = JSON.parse(frame.body) as RealtimeEnvelope
        listener.handler(parsed)
      } catch {
        lastError.value = '实时消息解析失败，正在保持监听'
      }
    })
    activeSubs.set(topic, sub)
  }

  function subscribe<T = unknown>(topic: string, handler: (envelope: RealtimeEnvelope<T>) => void): () => void {
    const listener: TopicListener = {
      topic,
      handler: handler as (envelope: RealtimeEnvelope) => void,
    }
    listeners.set(topic, listener)
    attachTopic(topic, listener)
    return () => {
      listeners.delete(topic)
      const sub = activeSubs.get(topic)
      if (sub) {
        sub.unsubscribe()
        activeSubs.delete(topic)
      }
    }
  }

  function connect(): void {
    if (client) return
    connecting.value = true
    lastError.value = ''

    client = new Client({
      reconnectDelay: 4000,
      heartbeatIncoming: 10000,
      heartbeatOutgoing: 10000,
      beforeConnect: async () => {
        const ticket = await apiRequest<RealtimeTicketVO>('/realtime/tickets', { method: 'POST' })
        const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:'
        client!.brokerURL = `${protocol}//${window.location.host}/ws?ticket=${encodeURIComponent(ticket.ticket)}`
      },
    })

    client.onConnect = () => {
      connected.value = true
      connecting.value = false
      lastError.value = ''
      for (const [topic, listener] of listeners.entries()) {
        attachTopic(topic, listener)
      }
      options?.onConnect?.()
    }

    client.onWebSocketClose = () => {
      connected.value = false
      activeSubs.clear()
    }

    client.onStompError = (frame) => {
      connected.value = false
      connecting.value = false
      const message = frame.headers.message || '实时连接出现异常，正在尝试重连'
      lastError.value = message
      options?.onError?.(message)
    }

    client.activate()
  }

  function disconnect(): void {
    for (const sub of activeSubs.values()) {
      sub.unsubscribe()
    }
    activeSubs.clear()
    listeners.clear()
    if (client) {
      void client.deactivate()
      client = null
    }
    connected.value = false
    connecting.value = false
  }

  onBeforeUnmount(disconnect)

  return {
    connected,
    connecting,
    lastError,
    connect,
    disconnect,
    subscribe,
  }
}
