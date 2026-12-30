export class ApiError extends Error {
  constructor(message, code = 'REQUEST_ERROR', status = 0) {
    super(message)
    this.name = 'ApiError'
    this.code = code
    this.status = status
  }
}

const TOKEN_KEY = 'chatqy_auth_token'
let unauthorizedHandler = null

export function getAuthToken() {
  return localStorage.getItem(TOKEN_KEY) || ''
}

export function setAuthToken(token) {
  if (token) {
    localStorage.setItem(TOKEN_KEY, token)
  } else {
    localStorage.removeItem(TOKEN_KEY)
  }
}

export function setUnauthorizedHandler(handler) {
  unauthorizedHandler = handler
}

function authHeaders() {
  const token = getAuthToken()
  return token ? { Authorization: `Bearer ${token}` } : {}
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
  const hadToken = Boolean(getAuthToken())
  const headers = {
    Accept: 'application/json',
    ...authHeaders(),
    ...(options.headers || {}),
  }
  let body = options.body
  if (body !== undefined && body !== null && !(body instanceof FormData) && typeof body !== 'string') {
    headers['Content-Type'] = 'application/json'
    body = JSON.stringify(body)
  }

  let response
  try {
    response = await fetch(path, {
      ...options,
      headers,
      body,
    })
  } catch (error) {
    if (error?.name === 'AbortError') throw error
    throw new ApiError('无法连接后端服务，请确认后端已启动', 'NETWORK_ERROR')
  }
  if (response.status === 401 && hadToken) {
    unauthorizedHandler?.()
  }
  if (!response.ok) throw await parseErrorResponse(response)
  if (response.status === 204) return null
  return response.json()
}

export async function downloadCorpusFile(corpusId) {
  const hadToken = Boolean(getAuthToken())
  let response
  try {
    response = await fetch(`/api/manage/corpora/${encodeURIComponent(corpusId)}/export`, {
      headers: { ...authHeaders() },
    })
  } catch {
    throw new ApiError('无法连接后端服务，请确认后端已启动', 'NETWORK_ERROR')
  }
  if (response.status === 401 && hadToken) unauthorizedHandler?.()
  if (!response.ok) throw await parseErrorResponse(response)
  const disposition = response.headers.get('content-disposition') || ''
  const utf8Match = disposition.match(/filename\*=UTF-8''([^;]+)/i)
  const plainMatch = disposition.match(/filename="?([^";]+)"?/i)
  let filename = `corpus-${corpusId}.md`
  try {
    if (utf8Match) filename = decodeURIComponent(utf8Match[1])
    else if (plainMatch) filename = plainMatch[1]
  } catch {
    // 保留默认文件名
  }
  return { blob: await response.blob(), filename }
}

// ---------- Auth ----------

export function register(username, password) {
  return requestJson('/api/auth/register', {
    method: 'POST',
    body: { username, password },
  })
}

export function login(username, password) {
  return requestJson('/api/auth/login', {
    method: 'POST',
    body: { username, password },
  })
}

export function getMe() {
  return requestJson('/api/auth/me')
}

export function changePassword(oldPassword, newPassword) {
  return requestJson('/api/auth/password', {
    method: 'PUT',
    body: { oldPassword, newPassword },
  })
}

// ---------- Chat / Catalog ----------

export function listConversations() {
  return requestJson('/api/conversations')
}

export function createConversation(payload) {
  return requestJson('/api/conversations', {
    method: 'POST',
    body: payload,
  })
}

export function getConversation(conversationId) {
  return requestJson(`/api/conversations/${encodeURIComponent(conversationId)}`)
}

export function renameConversation(conversationId, title) {
  return requestJson(`/api/conversations/${encodeURIComponent(conversationId)}`, {
    method: 'PATCH',
    body: { title },
  })
}

export function deleteConversation(conversationId) {
  return requestJson(`/api/conversations/${encodeURIComponent(conversationId)}`, {
    method: 'DELETE',
  })
}

export function setConversationDebug(conversationId, enabled) {
  return requestJson(`/api/conversations/${encodeURIComponent(conversationId)}/debug`, {
    method: 'PUT',
    body: { enabled },
  })
}

export function listMessages(conversationId) {
  return requestJson(`/api/conversations/${encodeURIComponent(conversationId)}/messages`)
}

export function listMembers() {
  return requestJson('/api/members')
}

/**
 * 调用 POST SSE 流式接口。EventSource 只支持 GET，所以用 fetch + ReadableStream 手工解析 SSE。
 */
export async function streamMessage(conversationId, question, handlers = {}, signal) {
  const hadToken = Boolean(getAuthToken())
  let response
  try {
    response = await fetch(
      `/api/conversations/${encodeURIComponent(conversationId)}/messages/stream`,
      {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Accept: 'text/event-stream',
          ...authHeaders(),
        },
        body: JSON.stringify({ question }),
        signal,
      },
    )
  } catch (error) {
    if (error?.name === 'AbortError') throw error
    throw new ApiError('无法连接后端服务，请确认后端已启动', 'NETWORK_ERROR')
  }

  if (response.status === 401 && hadToken) {
    unauthorizedHandler?.()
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

// ---------- Manage: users ----------

export function manageListUsers() {
  return requestJson('/api/manage/users')
}

export function manageCreateUser(payload) {
  return requestJson('/api/manage/users', { method: 'POST', body: payload })
}

export function manageUpdateUser(userId, payload) {
  return requestJson(`/api/manage/users/${encodeURIComponent(userId)}`, {
    method: 'PUT',
    body: payload,
  })
}

export function manageDeleteUser(userId) {
  return requestJson(`/api/manage/users/${encodeURIComponent(userId)}`, { method: 'DELETE' })
}

// ---------- Manage: corpora ----------

export function manageListCorpora() {
  return requestJson('/api/manage/corpora')
}

export function manageUploadCorpus(file) {
  const form = new FormData()
  form.append('file', file)
  return requestJson('/api/manage/corpora', { method: 'POST', body: form })
}

export function manageDeleteCorpus(corpusId) {
  return requestJson(`/api/manage/corpora/${encodeURIComponent(corpusId)}`, { method: 'DELETE' })
}

// ---------- Manage: vector ----------

export function manageChunkStats(corpusId) {
  return requestJson(`/api/manage/vector/corpora/${encodeURIComponent(corpusId)}/chunk-stats`)
}

export function manageListChunks(corpusId, { status = '', keyword = '', page = 1, size = 20 } = {}) {
  const params = new URLSearchParams()
  if (status) params.set('status', status)
  if (keyword) params.set('keyword', keyword)
  params.set('page', String(page))
  params.set('size', String(size))
  return requestJson(
    `/api/manage/vector/corpora/${encodeURIComponent(corpusId)}/chunks?${params.toString()}`,
  )
}

export function manageStartIndex(corpusId, retryFailed = false) {
  return requestJson(
    `/api/manage/vector/corpora/${encodeURIComponent(corpusId)}/index?retryFailed=${retryFailed}`,
    { method: 'POST' },
  )
}

export function manageIndexStatus(corpusId) {
  return requestJson(`/api/manage/vector/corpora/${encodeURIComponent(corpusId)}/index/status`)
}

export function manageGetVectorSettings() {
  return requestJson('/api/manage/vector/settings')
}

export function manageUpdateVectorSettings(payload) {
  return requestJson('/api/manage/vector/settings', { method: 'PUT', body: payload })
}

// ---------- Manage: runtime configs ----------

export function manageGetConfigs() {
  return requestJson('/api/manage/configs')
}

export function manageUpdateGlobalConfig(values) {
  return requestJson('/api/manage/configs/global', { method: 'PUT', body: { values } })
}

export function manageUpdateConversationConfig(conversationId, values) {
  return requestJson(`/api/manage/configs/conversations/${encodeURIComponent(conversationId)}`, {
    method: 'PUT',
    body: { values },
  })
}

export function manageDeleteConversationConfig(conversationId, key) {
  return requestJson(
    `/api/manage/configs/conversations/${encodeURIComponent(conversationId)}?key=${encodeURIComponent(key)}`,
    { method: 'DELETE' },
  )
}

// ---------- Manage: members / speaker mappings ----------

export function manageListMembers() {
  return requestJson('/api/manage/members')
}

export function manageCreateMember(payload) {
  return requestJson('/api/manage/members', { method: 'POST', body: payload })
}

export function manageRenameMember(memberId, payload) {
  return requestJson(`/api/manage/members/${encodeURIComponent(memberId)}`, {
    method: 'PUT',
    body: payload,
  })
}

export function manageDeleteMember(memberId) {
  return requestJson(`/api/manage/members/${encodeURIComponent(memberId)}`, { method: 'DELETE' })
}

export function manageListSpeakerRows(corpusId) {
  const query = corpusId ? `?corpusId=${encodeURIComponent(corpusId)}` : ''
  return requestJson(`/api/manage/members/speakers${query}`)
}

export function manageMapSpeaker(payload) {
  return requestJson('/api/manage/members/mappings', { method: 'PUT', body: payload })
}

export function manageUnmapSpeaker(corpusId, speaker) {
  const params = new URLSearchParams({
    corpusId: String(corpusId),
    speaker,
  })
  return requestJson(`/api/manage/members/mappings?${params.toString()}`, { method: 'DELETE' })
}

// ---------- Manage: evaluation ----------

export function manageListQuestions() {
  return requestJson('/api/manage/evaluation/questions')
}

export function manageCreateQuestion(payload) {
  return requestJson('/api/manage/evaluation/questions', { method: 'POST', body: payload })
}

export function manageUpdateQuestion(questionId, payload) {
  return requestJson(`/api/manage/evaluation/questions/${encodeURIComponent(questionId)}`, {
    method: 'PUT',
    body: payload,
  })
}

export function manageDeleteQuestion(questionId) {
  return requestJson(`/api/manage/evaluation/questions/${encodeURIComponent(questionId)}`, {
    method: 'DELETE',
  })
}

export function manageRunQuestion(questionId) {
  return requestJson(`/api/manage/evaluation/questions/${encodeURIComponent(questionId)}/run`, {
    method: 'POST',
  })
}

export function manageRunEvaluation(payload = {}) {
  return requestJson('/api/manage/evaluation/run', { method: 'POST', body: payload })
}

export function manageLatestEvaluation() {
  return requestJson('/api/manage/evaluation/latest')
}

// ---------- Manage: analytics ----------

export function manageOverview() {
  return requestJson('/api/manage/analytics/overview')
}

export function manageTokensByDay(limit = 30) {
  return requestJson(`/api/manage/analytics/tokens/by-day?limit=${limit}`)
}

export function manageTokensByUser() {
  return requestJson('/api/manage/analytics/tokens/by-user')
}

export function manageTokensByModel() {
  return requestJson('/api/manage/analytics/tokens/by-model')
}

export function manageConversations(limit = 100) {
  return requestJson(`/api/manage/analytics/conversations?limit=${limit}`)
}

export function manageConversationMessages(conversationId) {
  return requestJson(`/api/manage/analytics/conversations/${encodeURIComponent(conversationId)}/messages`)
}