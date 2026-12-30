<script setup>
import { computed, ref } from 'vue'
import ManageAnalytics from './ManageAnalytics.vue'
import ManageCorpora from './ManageCorpora.vue'
import ManageMembers from './ManageMembers.vue'
import ManageVectors from './ManageVectors.vue'
import ManageConfigs from './ManageConfigs.vue'
import ManageEvaluation from './ManageEvaluation.vue'
import ManageUsers from './ManageUsers.vue'

const props = defineProps({
  user: { type: Object, required: true },
})

const emit = defineEmits(['back', 'logout'])

const tabs = [
  { key: 'analytics', label: '数据分析', component: ManageAnalytics },
  { key: 'corpora', label: '语料管理', component: ManageCorpora },
  { key: 'members', label: '群友管理', component: ManageMembers },
  { key: 'vectors', label: '向量管理', component: ManageVectors },
  { key: 'configs', label: '参数管理', component: ManageConfigs },
  { key: 'evaluation', label: '测试评测', component: ManageEvaluation },
  { key: 'users', label: '用户管理', component: ManageUsers },
]
const activeTab = ref('analytics')
const activeComponent = computed(
  () => tabs.find((tab) => tab.key === activeTab.value)?.component || ManageAnalytics,
)
</script>

<template>
  <div class="manage-shell">
    <header class="manage-header">
      <div class="brand">
        <div class="brand-logo">Q</div>
        <div>
          <div class="brand-title">ChatQy 管理后台</div>
          <div class="brand-subtitle">语料 · 群友 · 向量 · 参数 · 评测 · 数据分析</div>
        </div>
      </div>
      <div class="manage-header-actions">
        <span class="manage-user">{{ user.username }}（管理员）</span>
        <button type="button" class="secondary-button" @click="emit('back')">返回聊天</button>
        <button type="button" class="secondary-button" @click="emit('logout')">退出登录</button>
      </div>
    </header>

    <nav class="manage-tabs">
      <button
        v-for="tab in tabs"
        :key="tab.key"
        type="button"
        class="manage-tab"
        :class="{ active: activeTab === tab.key }"
        @click="activeTab = tab.key"
      >
        {{ tab.label }}
      </button>
    </nav>

    <main class="manage-content">
      <component :is="activeComponent" :key="activeTab" :user="user" />
    </main>
  </div>
</template>