<script setup>
const props = defineProps({
  conversations: { type: Array, default: () => [] },
  activeId: { type: Number, default: null },
  user: { type: Object, required: true },
  loading: { type: Boolean, default: false },
  error: { type: String, default: '' },
  busy: { type: Boolean, default: false },
})

const emit = defineEmits(['select', 'new', 'refresh', 'manage', 'logout'])

function formatTime(value) {
  if (!value) return ''
  return String(value).replace('T', ' ').slice(5, 16)
}

function initial(name) {
  return (name || '?').slice(0, 1).toUpperCase()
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

    <div class="account-box">
      <div class="account-avatar">{{ initial(user.username) }}</div>
      <div class="account-info">
        <div class="account-name">{{ user.username }}</div>
        <div class="account-role">{{ user.role === 'admin' ? '管理员' : '普通用户' }}</div>
      </div>
      <button type="button" class="text-button" :disabled="busy" @click="emit('logout')">退出</button>
    </div>

    <button
      v-if="user.role === 'admin'"
      type="button"
      class="secondary-button manage-entry"
      :disabled="busy"
      @click="emit('manage')"
    >
      管理后台
    </button>

    <button class="new-chat-button" type="button" :disabled="busy" @click="emit('new')">
      <span>＋</span> 新建会话
    </button>

    <div class="sidebar-section-title">
      <span>会话记录</span>
      <span class="sidebar-title-right">
        <button type="button" class="mini-icon-button" title="刷新会话列表" :disabled="loading || busy" @click="emit('refresh')">
          ⟳
        </button>
        <span v-if="conversations.length" class="count-badge">{{ conversations.length }}</span>
      </span>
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
      <span class="status-dot active"></span>
      已登录 · 会话与聊天记录按账号隔离
    </div>
  </aside>
</template>