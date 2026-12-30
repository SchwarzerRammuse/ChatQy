<script setup>
import { onMounted, reactive, ref } from 'vue'
import AuthView from './components/AuthView.vue'
import Sidebar from './components/Sidebar.vue'
import ChatPanel from './components/ChatPanel.vue'
import NewConversationModal from './components/NewConversationModal.vue'
import ManageApp from './components/manage/ManageApp.vue'
import {
  ApiError,
  createConversation,
  deleteConversation,
  getAuthToken,
  getConversation,
  getMe,
  listConversations,
  listMembers,
  listMessages,
  renameConversation,
  setAuthToken,
  setConversationDebug,
  setUnauthorizedHandler,
  streamMessage,
} from './api/chat.js'

const USER_KEY = 'chatqy_auth_user'

const currentUser = ref(null)
const authChecking = ref(true)
const view = ref('chat')

const conversations = ref([])
const members = ref([])
const activeConversationId = ref(null)
const activeConversation = ref(null)
const messages = ref([])
const loadingConversations = ref(false)
const loadingMessages = ref(false)
const sidebarError = ref('')
const chatError = ref('')
const isStreaming = ref(false)
const showNewConversation = ref(false)
const creatingConversation = ref(false)
const createError = ref('')
const toast = ref('')

let selectionSeq = 0
let streamController = null
let toastTimer = null

function errorMessage(error) {
  if (error instanceof ApiError) return error.message
  if (error?.message) return error.message
  return '请求失败，请稍后重试'
}

function showToast(message) {
  toast.value = message
  if (toastTimer) clearTimeout(toastTimer)
  toastTimer = setTimeout(() => {
    toast.value = ''
  }, 2600)
}

function resetChatState() {
  selectionSeq++
  activeConversationId.value = null
  activeConversation.value = null
  conversations.value = []
  messages.value = []
  chatError.value = ''
  sidebarError.value = ''
  loadingMessages.value = false
  loadingConversations.value = false
}

function handleLogout(message = '') {
  streamController?.abort()
  setAuthToken('')
  localStorage.removeItem(USER_KEY)
  currentUser.value = null
  view.value = 'chat'
  resetChatState()
  if (message) showToast(message)
}

setUnauthorizedHandler(() => {
  if (currentUser.value) {
    handleLogout('登录已失效，请重新登录')
  }
})

async function handleAuthenticated(session) {
  currentUser.value = session.user
  localStorage.setItem(USER_KEY, JSON.stringify(session.user))
  view.value = 'chat'
  await Promise.all([loadConversations(), loadMembers()])
}

async function loadMembers() {
  try {
    const list = await listMembers()
    members.value = Array.isArray(list) ? list : []
  } catch {
    members.value = []
  }
}

async function loadConversations({ keepActive = true, autoSelect = true } = {}) {
  loadingConversations.value = true
  sidebarError.value = ''
  try {
    const list = await listConversations()
    conversations.value = Array.isArray(list) ? list : []
    if (keepActive && activeConversationId.value) {
      const current = conversations.value.find((item) => item.id === activeConversationId.value)
      if (current) activeConversation.value = { ...activeConversation.value, ...current }
    }
    if (autoSelect && !activeConversationId.value && conversations.value.length) {
      await selectConversation(conversations.value[0].id)
    }
  } catch (error) {
    sidebarError.value = errorMessage(error)
  } finally {
    loadingConversations.value = false
  }
}

async function selectConversation(conversationId) {
  if (isStreaming.value) return
  const seq = ++selectionSeq
  activeConversationId.value = conversationId
  activeConversation.value =
    conversations.value.find((item) => item.id === conversationId) || { id: conversationId }
  messages.value = []
  chatError.value = ''
  loadingMessages.value = true
  try {
    const [conversation, history] = await Promise.all([
      getConversation(conversationId),
      listMessages(conversationId),
    ])
    if (seq !== selectionSeq) return
    activeConversation.value = conversation
    messages.value = Array.isArray(history) ? history : []
  } catch (error) {
    if (seq !== selectionSeq) return
    chatError.value = errorMessage(error)
  } finally {
    if (seq === selectionSeq) loadingMessages.value = false
  }
}

function openNewConversation() {
  if (isStreaming.value) return
  createError.value = ''
  loadMembers()
  showNewConversation.value = true
}

async function handleCreateConversation(payload) {
  creatingConversation.value = true
  createError.value = ''
  try {
    const created = await createConversation(payload)
    showNewConversation.value = false
    await loadConversations({ keepActive: false, autoSelect: false })
    activeConversationId.value = null
    activeConversation.value = null
    messages.value = []
    await selectConversation(created.id)
    await loadConversations({ keepActive: true, autoSelect: false })
  } catch (error) {
    createError.value = errorMessage(error)
  } finally {
    creatingConversation.value = false
  }
}

async function handleRenameConversation(conversation) {
  if (isStreaming.value) return
  const nextTitle = window.prompt('请输入新的会话标题', conversation.title || '')
  if (nextTitle === null) return
  const title = nextTitle.trim()
  if (!title) {
    showToast('会话标题不能为空')
    return
  }
  try {
    const updated = await renameConversation(conversation.id, title)
    if (activeConversationId.value === conversation.id) {
      activeConversation.value = updated
    }
    await loadConversations({ keepActive: true, autoSelect: false })
    showToast('会话已重命名')
  } catch (error) {
    chatError.value = errorMessage(error)
  }
}

async function handleDeleteConversation(conversation) {
  if (isStreaming.value) return
  if (!window.confirm(`确认删除会话「${conversation.title || '新会话'}」及其聊天记录吗？`)) return
  try {
    await deleteConversation(conversation.id)
    if (activeConversationId.value === conversation.id) {
      selectionSeq++
      activeConversationId.value = null
      activeConversation.value = null
      messages.value = []
    }
    await loadConversations({ keepActive: false, autoSelect: true })
    showToast('会话已删除')
  } catch (error) {
    chatError.value = errorMessage(error)
  }
}

async function handleToggleDebug(conversation) {
  if (isStreaming.value || !conversation) return
  try {
    const updated = await setConversationDebug(conversation.id, !conversation.debugEnabled)
    conversations.value = conversations.value.map((item) =>
      item.id === updated.id ? { ...item, ...updated } : item,
    )
    if (activeConversationId.value === updated.id) {
      activeConversation.value = { ...activeConversation.value, ...updated }
    }
    showToast(updated.debugEnabled ? '已开启本会话调试模式' : '已关闭本会话调试模式')
  } catch (error) {
    chatError.value = errorMessage(error)
  }
}

async function refreshActiveConversationMeta(conversationId) {
  try {
    const [conversation, list] = await Promise.all([
      getConversation(conversationId),
      listConversations(),
    ])
    if (activeConversationId.value === conversationId) {
      activeConversation.value = conversation
    }
    conversations.value = Array.isArray(list) ? list : []
  } catch {
    // 刷新元数据失败不影响已经展示的回答
  }
}

async function syncMessagesAfterFailure(conversationId) {
  if (activeConversationId.value !== conversationId) return
  try {
    const history = await listMessages(conversationId)
    messages.value = Array.isArray(history) ? history : []
  } catch {
    // 保留当前本地消息
  }
}

async function handleSend(question) {
  if (!activeConversation.value || isStreaming.value) return
  const conversationId = activeConversationId.value
  chatError.value = ''

  const localUserMessage = reactive({
    id: `local-user-${Date.now()}`,
    role: 'user',
    content: question,
    citations: [],
    local: true,
  })
  const assistantPlaceholder = reactive({
    id: `local-assistant-${Date.now()}`,
    role: 'assistant',
    content: '',
    citations: [],
    streaming: true,
    answered: null,
    model: null,
    latencyMs: null,
    usage: null,
    local: true,
  })
  messages.value.push(localUserMessage, assistantPlaceholder)
  isStreaming.value = true
  streamController = new AbortController()

  let finalExchange = null
  let streamError = null

  try {
    await streamMessage(
      conversationId,
      question,
      {
        onDelta(text) {
          assistantPlaceholder.content += text
        },
        onDone(exchange) {
          finalExchange = exchange
          const answer = exchange.answer || {}
          Object.assign(assistantPlaceholder, {
            id: exchange.assistantMessageId ?? assistantPlaceholder.id,
            content: answer.answer || assistantPlaceholder.content,
            citations: answer.citations || [],
            usage: answer.usage || null,
            model: answer.model || null,
            latencyMs: answer.latencyMs ?? null,
            answered: answer.answered ?? null,
            debugTrace: answer.debugTrace || null,
            streaming: false,
            local: false,
          })
          localUserMessage.id = exchange.userMessageId ?? localUserMessage.id
          localUserMessage.local = false
        },
        onError(error) {
          streamError = error
        },
      },
      streamController.signal,
    )
    if (streamError) throw streamError
    if (!finalExchange) throw new ApiError('流式响应未返回完整结果', 'STREAM_INCOMPLETE')

    await refreshActiveConversationMeta(conversationId)
    showToast('回答已生成并保存')
  } catch (error) {
    const aborted = error?.name === 'AbortError'
    if (aborted) {
      chatError.value = '已停止生成，本轮用户消息已保存'
      showToast('已停止生成')
    } else {
      chatError.value = errorMessage(error)
    }
    await syncMessagesAfterFailure(conversationId)
  } finally {
    isStreaming.value = false
    streamController = null
  }
}

function handleStop() {
  streamController?.abort()
}

function handleGoManage() {
  if (isStreaming.value) return
  view.value = 'manage'
}

function handleBackToChat() {
  view.value = 'chat'
  loadMembers()
  loadConversations({ keepActive: Boolean(activeConversationId.value), autoSelect: !activeConversationId.value })
}

onMounted(async () => {
  if (getAuthToken()) {
    try {
      const user = await getMe()
      currentUser.value = user
      localStorage.setItem(USER_KEY, JSON.stringify(user))
      await Promise.all([loadConversations(), loadMembers()])
    } catch {
      setAuthToken('')
      localStorage.removeItem(USER_KEY)
    }
  }
  authChecking.value = false
})
</script>

<template>
  <div v-if="authChecking" class="auth-page">
    <div class="messages-placeholder"><span class="spinner"></span> 正在恢复登录状态…</div>
  </div>

  <AuthView v-else-if="!currentUser" @authenticated="handleAuthenticated" />

  <ManageApp
    v-else-if="view === 'manage' && currentUser.role === 'admin'"
    :user="currentUser"
    @back="handleBackToChat"
    @logout="handleLogout()"
  />

  <div v-else class="app-shell">
    <Sidebar
      :conversations="conversations"
      :active-id="activeConversationId"
      :user="currentUser"
      :loading="loadingConversations"
      :error="sidebarError"
      :busy="isStreaming"
      @select="selectConversation"
      @new="openNewConversation"
      @refresh="loadConversations()"
      @manage="handleGoManage"
      @logout="handleLogout()"
    />

    <main class="chat-main">
      <ChatPanel
        v-if="activeConversation"
        :conversation="activeConversation"
        :messages="messages"
        :streaming="isStreaming"
        :loading="loadingMessages"
        :error="chatError"
        :show-citations="currentUser.role === 'admin'"
        :can-debug="currentUser.role === 'admin'"
        @send="handleSend"
        @stop="handleStop"
        @rename="handleRenameConversation"
        @delete="handleDeleteConversation"
        @toggle-debug="handleToggleDebug"
      />

      <section v-else class="welcome">
        <div class="welcome-card">
          <div class="welcome-badge">ChatQy · RAG Chat</div>
          <h1>把群聊记录变成可以对话的知识库</h1>
          <p>
            选择左侧某个会话继续聊天，或新建一个会话，挑选一个虚拟群友（或直接通用问答），
            体验流式输出的群聊 RAG 问答。
          </p>
          <div class="welcome-points">
            <div><span>01</span> 向量召回 + rerank 精排</div>
            <div><span>02</span> 人设化 Prompt 与 SSE 流式输出</div>
            <div><span>03</span> 全库知识统一检索与会话历史保存</div>
          </div>
          <button type="button" class="primary-button large-button" @click="openNewConversation">
            新建会话，开始聊天
          </button>
          <p class="welcome-note">
            登录会话与聊天记录按当前账号隔离；全部语料统一检索，管理员可在管理后台维护群友与发言人昵称映射。
          </p>
        </div>
      </section>
    </main>

    <NewConversationModal
      :visible="showNewConversation"
      :members="members"
      :loading="creatingConversation"
      :error="createError"
      @close="showNewConversation = false"
      @submit="handleCreateConversation"
    />

    <transition name="toast">
      <div v-if="toast" class="toast">{{ toast }}</div>
    </transition>
  </div>
</template>