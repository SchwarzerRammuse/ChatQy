<script setup>
import { computed, nextTick, ref, watch } from 'vue'
import MessageBubble from './MessageBubble.vue'

const props = defineProps({
  conversation: { type: Object, required: true },
  messages: { type: Array, default: () => [] },
  streaming: { type: Boolean, default: false },
  loading: { type: Boolean, default: false },
  error: { type: String, default: '' },
  showCitations: { type: Boolean, default: false },
  canDebug: { type: Boolean, default: false },
})

const emit = defineEmits(['send', 'stop', 'rename', 'delete', 'toggle-debug'])

const draft = ref('')
const messagesEl = ref(null)
const textareaEl = ref(null)

const canSend = computed(() => draft.value.trim().length > 0 && !props.streaming)

const displayMessages = computed(() => {
  const persona = props.conversation.personaSender
  return props.messages.map((message) => ({
    ...message,
    personaLabel: persona ? `模拟群友 · ${persona}` : 'ChatQy 助手',
  }))
})

function scrollToBottom() {
  nextTick(() => {
    if (messagesEl.value) {
      messagesEl.value.scrollTop = messagesEl.value.scrollHeight
    }
  })
}

watch(
  () => [
    props.messages.length,
    props.messages[props.messages.length - 1]?.content?.length || 0,
    props.loading,
  ],
  scrollToBottom,
)

function autoResize() {
  const el = textareaEl.value
  if (!el) return
  el.style.height = 'auto'
  el.style.height = `${Math.min(el.scrollHeight, 180)}px`
}

function submit() {
  if (!canSend.value) return
  const text = draft.value.trim()
  draft.value = ''
  nextTick(autoResize)
  emit('send', text)
}

function onKeydown(event) {
  if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
    event.preventDefault()
    submit()
  }
}
</script>

<template>
  <section class="chat-panel">
    <header class="chat-header">
      <div class="chat-header-main">
        <h1>{{ conversation.title || '新会话' }}</h1>
        <div class="chat-header-tags">
          <span class="tag">全库知识库</span>
          <span v-if="conversation.personaSender" class="tag persona-tag">
            模拟群友：{{ conversation.personaSender }}
          </span>
          <span v-else class="tag">通用群聊问答</span>
          <span v-if="conversation.debugEnabled" class="tag debug-tag">Debug 链路</span>
        </div>
      </div>
      <div class="chat-header-actions">
        <button
          v-if="canDebug"
          type="button"
          class="ghost-button debug-toggle"
          :class="{ active: conversation.debugEnabled }"
          :disabled="streaming"
          :title="conversation.debugEnabled ? '关闭后本会话后续回答不再记录数据链路' : '开启后本会话后续回答会记录完整数据链路'"
          @click="emit('toggle-debug', conversation)"
        >
          {{ conversation.debugEnabled ? '调试模式：开' : '调试模式：关' }}
        </button>
        <button
          type="button"
          class="ghost-button"
          :disabled="streaming"
          @click="emit('rename', conversation)"
        >
          重命名
        </button>
        <button
          type="button"
          class="ghost-button danger-text"
          :disabled="streaming"
          @click="emit('delete', conversation)"
        >
          删除
        </button>
        <div class="header-status" :class="{ active: streaming }">
          <span class="status-dot"></span>
          {{ streaming ? '正在生成…' : 'RAG 已就绪' }}
        </div>
      </div>
    </header>

    <div ref="messagesEl" class="messages-scroll">
      <div v-if="error" class="error-banner">
        <span>{{ error }}</span>
      </div>

      <div v-if="loading" class="messages-placeholder">
        <span class="spinner"></span> 正在加载聊天记录…
      </div>

      <div v-else-if="!messages.length" class="empty-chat">
        <div class="empty-chat-icon">💬</div>
        <h2>和{{ conversation.personaSender ? `「${conversation.personaSender}」` : '群聊知识库' }}打个招呼吧</h2>
        <p v-if="showCitations">输入一句群聊里常聊的话题，试试基于语料的流式回答，回答里的 [1]、[2] 可以点开看引用原文。</p>
        <p v-else>输入一句群聊里常聊的话题，试试基于群聊记录的流式回答。</p>
        <div class="example-prompts">
          <button type="button" class="example-chip" @click="draft = '最近群里都在聊什么？'">最近群里都在聊什么？</button>
          <button type="button" class="example-chip" @click="draft = '周末有什么安排？'">周末有什么安排？</button>
        </div>
      </div>

      <template v-else>
        <MessageBubble
          v-for="message in displayMessages"
          :key="message.id"
          :message="message"
          :show-citations="showCitations"
          :show-debug="showCitations && conversation.debugEnabled"
        />
      </template>
    </div>

    <footer class="composer-wrap">
      <div class="composer">
        <textarea
          ref="textareaEl"
          v-model="draft"
          rows="1"
          class="composer-input"
          placeholder="输入问题，Enter 发送，Shift + Enter 换行"
          :disabled="loading"
          @input="autoResize"
          @keydown="onKeydown"
        ></textarea>
        <button
          v-if="streaming"
          type="button"
          class="send-button stop-button"
          title="停止生成"
          @click="emit('stop')"
        >
          停止
        </button>
        <button
          v-else
          type="button"
          class="send-button"
          :disabled="!canSend || loading"
          title="发送"
          @click="submit"
        >
          <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true">
            <path fill="currentColor" d="M3.4 20.4 21 12 3.4 3.6 3.4 10l12.6 2-12.6 2z" />
          </svg>
        </button>
      </div>
      <p v-if="showCitations" class="composer-tip">回答依据全部已入库语料的聊天记录生成；点开引用可核对原文与检索分数。</p>
      <p v-else class="composer-tip">回答依据已入库的聊天记录生成。</p>
    </footer>
  </section>
</template>