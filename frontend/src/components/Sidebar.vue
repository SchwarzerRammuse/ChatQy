<script setup>
import { ref, watch } from 'vue'

const props = defineProps({
  conversations: { type: Array, default: () => [] },
  activeId: { type: Number, default: null },
  userId: { type: [String, Number], default: '1' },
  loading: { type: Boolean, default: false },
  error: { type: String, default: '' },
  busy: { type: Boolean, default: false },
})

const emit = defineEmits(['select', 'new', 'update:userId', 'refresh'])

const localUserId = ref(String(props.userId ?? ''))

watch(
  () => props.userId,
  (value) => {
    localUserId.value = String(value ?? '')
  },
)

function commitUserId() {
  const value = localUserId.value.trim()
  emit('update:userId', value)
}

function formatTime(value) {
  if (!value) return ''
  return String(value).replace('T', ' ').slice(5, 16)
}
</script>

<template>
  <aside class="sidebar">
    <div class="brand">
      <div class="brand-logo">Q</div>
      <div>
        <div class="brand-title">ChatQy</div>
        <div class="brand-subtitle">群聊知识库 · 群友模拟器</div>
      </div>
    </div>

    <div class="dev-user-box">
      <label for="userIdInput">本地开发用户 ID</label>
      <div class="inline-field">
        <input
          id="userIdInput"
          v-model="localUserId"
          class="text-input"
          inputmode="numeric"
          placeholder="例如 1"
          :disabled="busy"
          @change="commitUserId"
          @keydown.enter.prevent="commitUserId"
        />
        <button class="icon-button" type="button" title="刷新会话列表" :disabled="loading || busy" @click="emit('refresh')">
          ⟳
        </button>
      </div>
      <p class="field-hint">登录接入前先手动填写，用来区分会话列表归属。</p>
    </div>

    <button class="new-chat-button" type="button" :disabled="busy" @click="emit('new')">
      <span>＋</span> 新建会话
    </button>

    <div class="sidebar-section-title">
      <span>会话记录</span>
      <span v-if="conversations.length" class="count-badge">{{ conversations.length }}</span>
    </div>

    <div class="conversation-list">
      <p v-if="error" class="sidebar-error">{{ error }}</p>
      <div v-else-if="loading" class="sidebar-empty">正在加载会话…</div>
      <div v-else-if="!conversations.length" class="sidebar-empty">
        还没有会话<br />点击上方“新建会话”开始聊天
      </div>
      <button
        v-for="item in conversations"
        :key="item.id"
        type="button"
        class="conversation-item"
        :class="{ active: item.id === activeId }"
        :disabled="busy"
        @click="emit('select', item.id)"
      >
        <div class="conversation-icon">{{ (item.title || '新').slice(0, 1) }}</div>
        <div class="conversation-info">
          <div class="conversation-title">{{ item.title || '新会话' }}</div>
          <div class="conversation-meta">
            <span v-if="item.personaSender">{{ item.personaSender }}</span>
            <span v-else>通用群聊</span>
            <span>·</span>
            <span>语料 #{{ item.corpusId }}</span>
          </div>
        </div>
        <div class="conversation-time">{{ formatTime(item.updatedAt) }}</div>
      </button>
    </div>

    <div class="sidebar-footer">
      <span class="status-dot"></span>
      本地开发模式 · 登录功能后续接入
    </div>
  </aside>
</template>