export class ApiError extends Error {
  constructor(message, code = 'REQUEST_ERROR', status = 0) {
    super(message)
    this.name = 'ApiError'
    this.code = code
    this.status = status
  }
}

async function parseErrorResponse(response) {
  let payload = null
  try {
    payload = await response.json()
  } catch {
    // 非 JSON 响应时使用通用文案
  }
  const message = payload?.message || `请求失败（HTTP ${response.status}）`
  return new ApiError(message, payload?.code || 'HTTP_ERROR', response.status)
}

async function requestJson(path, options = {}) {
  let response
  try {
    response = await fetch(path, {
      headers: {
        Accept: 'application/json',
        ...(options.body ? { 'Content-Type': 'application/json' } : {}),
        ...(options.headers || {}),
      },
      ...options,
    })
  } catch (error) {
    if (error?.name === 'AbortError') throw error
    throw new ApiError('无法连接后端服务，请确认后端已启动', 'NETWORK_ERROR')
  }
  if (!response.ok) throw await parseErrorResponse(response)
  if (response.status === 204) return null
  return response.json()
}

export function listConversations(userId) {
  return requestJson(`/api/conversations?userId=${encodeURIComponent(userId)}`)
}

export function createConversation(payload) {
  return requestJson('/api/conversations', {
    method: 'POST',
    body: JSON.stringify(payload),
  })
}

export function getConversation(conversationId) {
  return requestJson(`/api/conversations/${encodeURIComponent(conversationId)}`)
}

export function listMessages(conversationId) {
  return requestJson(`/api/conversations/${encodeURIComponent(conversationId)}/messages`)
}

/**
 * 调用 POST SSE 流式接口。EventSource 只支持 GET，所以用 fetch + ReadableStream 手工解析 SSE。
 */
export async function streamMessage(conversationId, question, handlers = {}, signal) {
  let response
  try {
    response = await fetch(
      `/api/conversations/${encodeURIComponent(conversationId)}/messages/stream`,
      {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Accept: 'text/event-stream',
        },
        body: JSON.stringify({ question }),
        signal,
      },
    )
  } catch (error) {
    if (error?.name === 'AbortError') throw error
    throw new ApiError('无法连接后端服务，请确认后端已启动', 'NETWORK_ERROR')
  }

  if (!response.ok) {
    throw await parseErrorResponse(response)
  }
  if (!response.body) {
    throw new ApiError('浏览器不支持流式响应读取', 'STREAM_UNSUPPORTED')
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''

  try {
    while (true) {
      const { value, done } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true })
      buffer = buffer.replace(/\r\n/g, '\n')

      let boundary
      while ((boundary = buffer.indexOf('\n\n')) !== -1) {
        const rawBlock = buffer.slice(0, boundary)
        buffer = buffer.slice(boundary + 2)
        dispatchSseBlock(rawBlock, handlers)
      }
    }
    buffer += decoder.decode()
    buffer = buffer.replace(/\r\n/g, '\n')
    if (buffer.trim()) dispatchSseBlock(buffer, handlers)
  } catch (error) {
    if (error?.name === 'AbortError') throw error
    if (error instanceof ApiError) throw error
    throw new ApiError('读取流式响应失败', 'STREAM_READ_ERROR')
  } finally {
    try {
      reader.releaseLock()
    } catch {
      // ignore
    }
  }
}

function dispatchSseBlock(rawBlock, handlers) {
  const lines = rawBlock.split('\n')
  let eventName = 'message'
  const dataLines = []
  for (const line of lines) {
    if (!line || line.startsWith(':')) continue
    if (line.startsWith('event:')) {
      eventName = line.slice(6).trim()
    } else if (line.startsWith('data:')) {
      dataLines.push(line.slice(5).trimStart())
    }
  }
  if (!dataLines.length) return

  const rawData = dataLines.join('\n')
  let payload
  try {
    payload = JSON.parse(rawData)
  } catch {
    throw new ApiError('流式事件数据格式不正确', 'STREAM_PARSE_ERROR')
  }

  if (eventName === 'delta') {
    handlers.onDelta?.(payload.text ?? '')
  } else if (eventName === 'done') {
    handlers.onDone?.(payload)
  } else if (eventName === 'error') {
    handlers.onError?.(new ApiError(payload.message || '生成回答失败', payload.code || 'STREAM_ERROR'))
  }
}