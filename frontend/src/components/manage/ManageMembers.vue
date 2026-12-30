<script setup>
import { computed, onMounted, ref } from 'vue'
import {
  ApiError,
  manageCreateMember,
  manageDeleteMember,
  manageListMembers,
  manageListSpeakerRows,
  manageMapSpeaker,
  manageRenameMember,
  manageUnmapSpeaker,
} from '../../api/chat.js'

const members = ref([])
const speakerRows = ref([])
const loading = ref(false)
const saving = ref(false)
const newName = ref('')
const filterCorpusId = ref('')
const filterStatus = ref('')
const keyword = ref('')
const error = ref('')
const message = ref('')

function messageOf(err) {
  return err instanceof ApiError ? err.message : err?.message || '请求失败'
}

function time(value) {
  return value ? String(value).replace('T', ' ').slice(0, 19) : '-'
}

const corpusOptions = computed(() => {
  const map = new Map()
  for (const row of speakerRows.value) {
    if (!map.has(row.corpusId)) map.set(row.corpusId, row.corpusName)
  }
  return Array.from(map.entries()).map(([id, name]) => ({ id, name }))
})

const mappedCount = computed(() => speakerRows.value.filter((row) => row.memberId).length)
const unmappedCount = computed(() => speakerRows.value.length - mappedCount.value)

const filteredRows = computed(() => {
  const text = keyword.value.trim().toLowerCase()
  return speakerRows.value.filter((row) => {
    if (filterCorpusId.value && String(row.corpusId) !== String(filterCorpusId.value)) return false
    if (filterStatus.value === 'mapped' && !row.memberId) return false
    if (filterStatus.value === 'unmapped' && row.memberId) return false
    if (text && !String(row.speaker).toLowerCase().includes(text)) return false
    return true
  })
})

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [memberList, rows] = await Promise.all([manageListMembers(), manageListSpeakerRows()])
    members.value = Array.isArray(memberList) ? memberList : []
    speakerRows.value = Array.isArray(rows) ? rows : []
  } catch (err) {
    error.value = messageOf(err)
  } finally {
    loading.value = false
  }
}

async function createMember() {
  error.value = ''
  message.value = ''
  const name = newName.value.trim()
  if (!name) {
    error.value = '请输入群友名称'
    return
  }
  saving.value = true
  try {
    const created = await manageCreateMember({ name })
    newName.value = ''
    message.value = `已创建群友「${created.name}」（#${created.id}）`
    await load()
  } catch (err) {
    error.value = messageOf(err)
  } finally {
    saving.value = false
  }
}

async function renameMember(member) {
  const next = window.prompt('请输入新的群友名称', member.name)
  if (next === null) return
  const name = next.trim()
  if (!name || name === member.name) return
  error.value = ''
  message.value = ''
  try {
    await manageRenameMember(member.id, { name })
    message.value = `群友 #${member.id} 已改名为「${name}」`
    await load()
  } catch (err) {
    error.value = messageOf(err)
  }
}

async function deleteMember(member) {
  const tip = member.speakerCount > 0
    ? `确认删除群友「${member.name}」吗？其 ${member.speakerCount} 条发言人映射也会一并删除，已有会话仍保留人设名称快照。`
    : `确认删除群友「${member.name}」吗？`
  if (!window.confirm(tip)) return
  error.value = ''
  message.value = ''
  try {
    await manageDeleteMember(member.id)
    message.value = `群友「${member.name}」已删除`
    await load()
  } catch (err) {
    error.value = messageOf(err)
  }
}

async function changeMapping(row, value) {
  error.value = ''
  message.value = ''
  try {
    if (value === '') {
      if (!row.memberId) return
      await manageUnmapSpeaker(row.corpusId, row.speaker)
      message.value = `已解除 ${row.corpusName} / ${row.speaker} 的映射`
    } else {
      const memberId = Number(value)
      await manageMapSpeaker({ corpusId: row.corpusId, speaker: row.speaker, memberId })
      const member = members.value.find((item) => item.id === memberId)
      message.value = `已把 ${row.corpusName} / ${row.speaker} 映射到「${member?.name || memberId}」`
    }
    await load()
  } catch (err) {
    error.value = messageOf(err)
    await load()
  }
}

async function unmap(row) {
  await changeMapping(row, '')
}

onMounted(load)
</script>

<template>
  <section class="manage-panel">
    <div class="panel-head">
      <div>
        <h2>群友管理</h2>
        <p>
          把语料里的原始发言人昵称映射到真实群友。chat 端只能选择已至少映射一个昵称的群友；
          一个群友可对应多个语料里的多个昵称（含同群改名），人设只影响回答口吻，检索始终覆盖全库。
        </p>
      </div>
      <button type="button" class="secondary-button" :disabled="loading" @click="load">刷新</button>
    </div>

    <p v-if="error" class="form-error">{{ error }}</p>
    <p v-if="message" class="success-text">{{ message }}</p>

    <div class="panel-block">
      <h3>新建真实群友</h3>
      <div class="inline-form">
        <label class="form-field compact-field">
          <span>群友名称（唯一）</span>
          <input v-model="newName" class="text-input" maxlength="64" placeholder="例如：张三" @keyup.enter="createMember" />
        </label>
        <button type="button" class="primary-button" :disabled="saving" @click="createMember">
          {{ saving ? '创建中…' : '创建群友' }}
        </button>
      </div>
      <p class="muted-text">未映射任何发言人的群友不会出现在 chat 端的新建会话下拉框中。</p>
    </div>

    <div class="panel-block">
      <h3>群友列表（{{ members.length }}）</h3>
      <div class="table-scroll">
        <table class="data-table">
          <thead>
            <tr><th>ID</th><th>群友名称</th><th>映射昵称数</th><th>覆盖消息数</th><th>已映射的发言人昵称</th><th>创建时间</th><th>操作</th></tr>
          </thead>
          <tbody>
            <tr v-for="member in members" :key="member.id">
              <td>{{ member.id }}</td>
              <td><strong>{{ member.name }}</strong></td>
              <td>{{ member.speakerCount }}</td>
              <td>{{ member.messageCount.toLocaleString('zh-CN') }}</td>
              <td class="text-cell">
                <template v-if="member.aliases?.length">
                  <div v-for="alias in member.aliases" :key="`${alias.corpusId}-${alias.speaker}`">
                    <span class="tag">{{ alias.corpusName }} / {{ alias.speaker }}（{{ alias.messageCount }} 条）</span>
                  </div>
                </template>
                <span v-else class="muted-text">尚未映射，chat 端不可选</span>
              </td>
              <td>{{ time(member.createdAt) }}</td>
              <td class="action-cell">
                <button type="button" class="small-button" :disabled="loading" @click="renameMember(member)">改名</button>
                <button type="button" class="small-button danger-button" :disabled="loading" @click="deleteMember(member)">删除</button>
              </td>
            </tr>
            <tr v-if="!members.length">
              <td colspan="7" class="empty-cell">{{ loading ? '加载中…' : '还没有群友，请先在上方创建' }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>

    <div class="panel-block">
      <div class="panel-block-head">
        <h3>语料发言人昵称映射（共 {{ speakerRows.length }} 个昵称，已映射 {{ mappedCount }}，未映射 {{ unmappedCount }}）</h3>
      </div>
      <div class="inline-form small-controls">
        <select v-model="filterCorpusId" class="text-input small-input">
          <option value="">全部语料</option>
          <option v-for="corpus in corpusOptions" :key="corpus.id" :value="String(corpus.id)">
            {{ corpus.name }}（#{{ corpus.id }}）
          </option>
        </select>
        <select v-model="filterStatus" class="text-input small-input">
          <option value="">全部状态</option>
          <option value="unmapped">仅未映射</option>
          <option value="mapped">仅已映射</option>
        </select>
        <input v-model="keyword" class="text-input small-input" placeholder="搜索发言人昵称" />
      </div>
      <div class="table-scroll">
        <table class="data-table">
          <thead>
            <tr><th>语料</th><th>原始发言人昵称 (speaker)</th><th>消息数</th><th>映射到真实群友</th><th>状态</th><th>操作</th></tr>
          </thead>
          <tbody>
            <tr v-for="row in filteredRows" :key="`${row.corpusId}-${row.speaker}`">
              <td>{{ row.corpusName }}（#{{ row.corpusId }}）</td>
              <td>{{ row.speaker }}</td>
              <td>{{ row.messageCount.toLocaleString('zh-CN') }}</td>
              <td>
                <select
                  class="text-input small-input"
                  :value="row.memberId ? String(row.memberId) : ''"
                  :disabled="loading || !members.length"
                  @change="changeMapping(row, $event.target.value)"
                >
                  <option value="">未映射</option>
                  <option v-for="member in members" :key="member.id" :value="String(member.id)">
                    {{ member.name }}（#{{ member.id }}）
                  </option>
                </select>
              </td>
              <td>
                <span v-if="row.memberId" class="status-pill indexed">已映射：{{ row.memberName }}</span>
                <span v-else class="status-pill failed">未映射</span>
              </td>
              <td class="action-cell">
                <button v-if="row.memberId" type="button" class="small-button" :disabled="loading" @click="unmap(row)">
                  解除映射
                </button>
                <span v-else class="muted-text">-</span>
              </td>
            </tr>
            <tr v-if="!filteredRows.length">
              <td colspan="6" class="empty-cell">{{ loading ? '加载中…' : '没有符合条件的发言人昵称' }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>
  </section>
</template>