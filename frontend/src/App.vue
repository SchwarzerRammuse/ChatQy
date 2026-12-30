<script setup>
import { onMounted, reactive, ref } from 'vue'
import Sidebar from './components/Sidebar.vue'
import ChatPanel from './components/ChatPanel.vue'
import NewConversationModal from './components/NewConversationModal.vue'
import {
  ApiError,
  createConversation,
  getConversation,
  listConversations,
  listMessages,
  streamMessage,
} from './api/chat.js'

const USER_ID_KEY = 'chatqy_user_id'
const CORPUS_ID_KEY = 'chatqy_corpus_id'

const userId = ref(localStorage.getItem(USER_ID_KEY) || '1')
const savedCorpusId = ref(localStorage.getItem(CORPUS_ID_KEY) || '')
const conversations = ref([])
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

function parsePositiveInt(value) {
  const text = String(value ?? '').trim()
  if (!/^\d+$/.test(text)) return null
  const number = Number(text)
  return Number.isSafeInteger(number) && number > 0 ? number : null
}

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

async function loadConversations({ keepActive = true, autoSelect = true } = {}) {
  const parsedUserId = parsePositiveInt(userId.value)
  if (!parsedUserId) {
    conversations.value = []
    sidebarError.value = '请输入大于 0 的用户 ID'
    return
  }
  loadingConversations.value = true
  sidebarError.value = ''
  try {
    const list = await listConversations(parsedUserId)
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

async function handleUserIdChange(value) {
  if (isStreaming.value) return
  userId.value = value
  localStorage.setItem(USER_ID_KEY, value)
  selectionSeq++
  activeConversationId.value = null
  activeConversation.value = null
  messages.value = []
  chatError.value = ''
  loadingMessages.value = false
  await loadConversations()
}

function openNewConversation() {
  if (isStreaming.value) return
  createError.value = ''
  showNewConversation.value = true
}

async function handleCreateConversation(payload) {
  creatingConversation.value = true
  createError.value = ''
  try {
    const created = await createConversation(payload)
    userId.value = String(payload.userId)
    localStorage.setItem(USER_ID_KEY, userId.value)
    savedCorpusId.value = String(payload.corpusId)
    localStorage.setItem(CORPUS_ID_KEY, savedCorpusId.value)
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

async function refreshActiveConversationMeta(conversationId) {
  try {
    const [conversation, list] = await Promise.all([
      getConversation(conversationId),
      listConversations(parsePositiveInt(userId.value) || parsePositiveInt(activeConversation.value?.userId) || 1),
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

onMounted(() => {
  loadConversations()
})
</script>

<template>
  <div class="app-shell">
    <Sidebar
      :conversations="conversations"
      :active-id="activeConversationId"
      :user-id="userId"
      :loading="loadingConversations"
      :error="sidebarError"
      :busy="isStreaming"
      @select="selectConversation"
      @new="openNewConversation"
      @update:userId="handleUserIdChange"
      @refresh="loadConversations()"
    />

    <main class="chat-main">
      <ChatPanel
        v-if="activeConversation"
        :conversation="activeConversation"
        :messages="messages"
        :streaming="isStreaming"
        :loading="loadingMessages"
        :error="chatError"
        @send="handleSend"
        @stop="handleStop"
      />

      <section v-else class="welcome">
        <div class="welcome-card">
          <div class="welcome-badge">ChatQy · RAG Chat</div>
          <h1>把群聊记录变成可以对话的知识库</h1>
          <p>
            选择左侧某个会话继续聊天，或新建一个会话，挑选语料库和虚拟群友，
            体验带引用、流式输出的群聊 RAG 问答。
          </p>
          <div class="welcome-points">
            <div><span>01</span> 向量召回 + rerank 精排</div>
            <div><span>02</span> SSE 流式输出</div>
            <div><span>03</span> 引用原文与检索分数可展开</div>
          </div>
          <button type="button" class="primary-button large-button" @click="openNewConversation">
            新建会话，开始聊天
          </button>
          <p class="welcome-note">当前为本地开发模式：用户登录尚未接入，新建会话时手动填写用户 ID 和语料 ID。</p>
        </div>
      </section>
    </main>

    <NewConversationModal
      :visible="showNewConversation"
      :default-user-id="userId"
      :default-corpus-id="savedCorpusId"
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