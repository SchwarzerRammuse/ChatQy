<script setup>
import { onMounted, reactive, ref } from 'vue'
import {
  ApiError,
  manageConversations,
  manageDeleteConversationConfig,
  manageGetConfigs,
  manageUpdateConversationConfig,
  manageUpdateGlobalConfig,
} from '../../api/chat.js'

const definitions = ref([])
const globalEntries = ref([])
const overrides = ref([])
const conversations = ref([])
const globalForm = reactive({})
const selectedConversationId = ref('')
const localForm = reactive({})
const loading = ref(false)
const saving = ref(false)
const error = ref('')
const message = ref('')

function messageOf(err) {
  return err instanceof ApiError ? err.message : err?.message || '请求失败'
}

function applyConfigOverview(data) {
  definitions.value = data.definitions || []
  globalEntries.value = data.global || []
  overrides.value = data.conversationOverrides || []
  const globalMap = Object.fromEntries(globalEntries.value.map((entry) => [entry.configKey, entry.configValue]))
  for (const def of definitions.value) {
    globalForm[def.key] = globalMap[def.key] ?? def.defaultValue
  }
  if (selectedConversationId.value) {
    fillLocalForm()
  }
}

function fillLocalForm() {
  const convId = Number(selectedConversationId.value)
  const existing = Object.fromEntries(
    overrides.value.filter((entry) => entry.scopeId === convId).map((entry) => [entry.configKey, entry.configValue]),
  )
  for (const def of definitions.value) {
    localForm[def.key] = existing[def.key] ?? ''
  }
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [configData, convList] = await Promise.all([manageGetConfigs(), manageConversations(200)])
    conversations.value = convList || []
    applyConfigOverview(configData)
    if (!selectedConversationId.value && conversations.value.length) {
      selectedConversationId.value = String(conversations.value[0].id)
      fillLocalForm()
    }
  } catch (err) {
    error.value = messageOf(err)
  } finally {
    loading.value = false
  }
}

async function saveGlobal() {
  saving.value = true
  error.value = ''
  message.value = ''
  try {
    const values = {}
    for (const def of definitions.value) {
      values[def.key] = String(globalForm[def.key] ?? '').trim()
    }
    const data = await manageUpdateGlobalConfig(values)
    applyConfigOverview(data)
    message.value = '全局参数已保存；新请求会立即使用新参数（评测与聊天均按 global 默认值 + 会话覆盖生效）'
  } catch (err) {
    error.value = messageOf(err)
  } finally {
    saving.value = false
  }
}

async function saveLocal() {
  const convId = Number(selectedConversationId.value)
  if (!convId) {
    error.value = '请先选择会话'
    return
  }
  const values = {}
  for (const def of definitions.value) {
    const raw = String(localForm[def.key] ?? '').trim()
    if (raw !== '') values[def.key] = raw
  }
  if (!Object.keys(values).length) {
    error.value = '请至少填写一个要覆盖的参数（留空表示跟随 global）'
    return
  }
  saving.value = true
  error.value = ''
  message.value = ''
  try {
    const data = await manageUpdateConversationConfig(convId, values)
    applyConfigOverview(data)
    fillLocalForm()
    message.value = `会话 #${convId} 的覆盖参数已保存`
  } catch (err) {
    error.value = messageOf(err)
  } finally {
    saving.value = false
  }
}

async function removeOverride(entry) {
  error.value = ''
  message.value = ''
  try {
    const data = await manageDeleteConversationConfig(entry.scopeId, entry.configKey)
    applyConfigOverview(data)
    fillLocalForm()
    message.value = `已删除会话 #${entry.scopeId} 的 ${entry.configKey} 覆盖`
  } catch (err) {
    error.value = messageOf(err)
  }
}

function changeConversation() {
  fillLocalForm()
}

onMounted(load)
</script>

<template>
  <section class="manage-panel">
    <div class="panel-head">
      <div>
        <h2>参数管理</h2>
        <p>application.yml 提供默认值；global 覆盖默认值；conversation 覆盖优先级最高（local 优先）。保存后新请求立即生效。</p>
      </div>
      <button type="button" class="secondary-button" :disabled="loading" @click="load">刷新参数</button>
    </div>

    <p v-if="error" class="form-error">{{ error }}</p>
    <p v-if="message" class="success-text">{{ message }}</p>

    <div class="panel-block">
      <h3>Global 全局参数</h3>
      <div class="config-grid">
        <label v-for="def in definitions" :key="def.key" class="form-field">
          <span>{{ def.key }} <em>{{ def.valueType }}</em></span>
          <input v-model="globalForm[def.key]" class="text-input" />
          <small>{{ def.description }} · 默认 {{ def.defaultValue }} · 范围 [{{ def.min }}, {{ def.max }}]</small>
        </label>
      </div>
      <div class="inline-form">
        <button type="button" class="primary-button" :disabled="saving || !definitions.length" @click="saveGlobal">
          {{ saving ? '保存中…' : '保存全局参数' }}
        </button>
      </div>
    </div>

    <div class="panel-block">
      <h3>会话级覆盖（local）</h3>
      <div class="inline-form">
        <label class="form-field compact-field">
          <span>选择会话</span>
          <select v-model="selectedConversationId" class="text-input" @change="changeConversation">
            <option value="" disabled>请选择会话</option>
            <option v-for="conv in conversations" :key="conv.id" :value="String(conv.id)">
              #{{ conv.id }} {{ conv.title || '未命名' }}（{{ conv.username }}）
            </option>
          </select>
        </label>
      </div>
      <p v-if="!conversations.length" class="muted-text">暂无会话；先聊天创建会话后再配置会话级覆盖。</p>
      <div v-else class="config-grid">
        <label v-for="def in definitions" :key="`local-${def.key}`" class="form-field">
          <span>{{ def.key }} <em>{{ def.valueType }}</em></span>
          <input v-model="localForm[def.key]" class="text-input" :placeholder="`留空跟随 global（默认 ${def.defaultValue}）`" />
          <small>{{ def.description }}</small>
        </label>
      </div>
      <div v-if="conversations.length" class="inline-form">
        <button type="button" class="primary-button" :disabled="saving" @click="saveLocal">保存会话覆盖</button>
      </div>

      <h4>当前已有会话覆盖</h4>
      <div class="table-scroll">
        <table class="data-table">
          <thead><tr><th>会话 ID</th><th>key</th><th>value</th><th>更新时间</th><th></th></tr></thead>
          <tbody>
            <tr v-for="entry in overrides" :key="`${entry.scopeId}-${entry.configKey}`">
              <td>#{{ entry.scopeId }}</td>
              <td>{{ entry.configKey }}</td>
              <td>{{ entry.configValue }}</td>
              <td>{{ entry.updatedAt ? String(entry.updatedAt).replace('T', ' ').slice(0, 19) : '-' }}</td>
              <td><button type="button" class="small-button danger-button" @click="removeOverride(entry)">删除</button></td>
            </tr>
            <tr v-if="!overrides.length"><td colspan="5" class="empty-cell">暂无会话级覆盖</td></tr>
          </tbody>
        </table>
      </div>
    </div>
  </section>
</template>