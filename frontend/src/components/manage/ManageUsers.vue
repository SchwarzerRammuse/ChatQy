<script setup>
import { onMounted, reactive, ref } from 'vue'
import {
  ApiError,
  manageCreateUser,
  manageDeleteUser,
  manageListUsers,
  manageUpdateUser,
} from '../../api/chat.js'

const props = defineProps({
  user: { type: Object, required: true },
})

const users = ref([])
const loading = ref(false)
const saving = ref(false)
const error = ref('')
const message = ref('')
const form = reactive({
  username: '',
  password: '',
  role: 'normal',
})

function messageOf(err) {
  return err instanceof ApiError ? err.message : err?.message || '请求失败'
}

function time(value) {
  return value ? String(value).replace('T', ' ').slice(0, 19) : '-'
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const list = await manageListUsers()
    users.value = Array.isArray(list) ? list : []
  } catch (err) {
    error.value = messageOf(err)
  } finally {
    loading.value = false
  }
}

async function createUser() {
  error.value = ''
  message.value = ''
  const username = form.username.trim()
  if (!username || !form.password) {
    error.value = '请输入用户名和密码'
    return
  }
  saving.value = true
  try {
    const created = await manageCreateUser({ username, password: form.password, role: form.role })
    message.value = `已创建用户 ${created.username}（#${created.id}）`
    form.username = ''
    form.password = ''
    form.role = 'normal'
    await load()
  } catch (err) {
    error.value = messageOf(err)
  } finally {
    saving.value = false
  }
}

async function changeRole(user, role) {
  if (role === user.role) return
  error.value = ''
  message.value = ''
  try {
    await manageUpdateUser(user.id, { role, enabled: user.enabled })
    message.value = `用户 ${user.username} 角色已改为 ${role}`
    await load()
  } catch (err) {
    error.value = messageOf(err)
  }
}

async function toggleEnabled(user) {
  error.value = ''
  message.value = ''
  const next = !user.enabled
  if (!window.confirm(`确认${next ? '启用' : '禁用'}用户 ${user.username} 吗？`)) return
  try {
    await manageUpdateUser(user.id, { role: user.role, enabled: next })
    message.value = `用户 ${user.username} 已${next ? '启用' : '禁用'}`
    await load()
  } catch (err) {
    error.value = messageOf(err)
  }
}

async function resetPassword(user) {
  const newPassword = window.prompt(`为 ${user.username} 设置新密码（至少 6 位）`)
  if (newPassword === null) return
  if (newPassword.length < 6) {
    error.value = '密码长度至少 6 位'
    return
  }
  error.value = ''
  message.value = ''
  try {
    await manageUpdateUser(user.id, { newPassword })
    message.value = `用户 ${user.username} 的密码已重置`
  } catch (err) {
    error.value = messageOf(err)
  }
}

async function removeUser(user) {
  if (!window.confirm(`确认删除用户 ${user.username} 吗？其会话和聊天记录也会一并删除。`)) return
  error.value = ''
  message.value = ''
  try {
    await manageDeleteUser(user.id)
    message.value = `用户 ${user.username} 已删除`
    await load()
  } catch (err) {
    error.value = messageOf(err)
  }
}

onMounted(load)
</script>

<template>
  <section class="manage-panel">
    <div class="panel-head">
      <div>
        <h2>用户管理</h2>
        <p>角色固定为 admin / normal；admin 可查看所有会话和进入管理后台，normal 只能访问自己的会话。</p>
      </div>
      <button type="button" class="secondary-button" :disabled="loading" @click="load">刷新用户</button>
    </div>

    <p v-if="error" class="form-error">{{ error }}</p>
    <p v-if="message" class="success-text">{{ message }}</p>

    <div class="panel-block">
      <h3>新建用户</h3>
      <div class="inline-form">
        <label class="form-field compact-field">
          <span>用户名</span>
          <input v-model="form.username" class="text-input" maxlength="32" placeholder="3-32 位" />
        </label>
        <label class="form-field compact-field">
          <span>初始密码</span>
          <input v-model="form.password" class="text-input" type="password" maxlength="128" placeholder="至少 6 位" />
        </label>
        <label class="form-field compact-field">
          <span>角色</span>
          <select v-model="form.role" class="text-input">
            <option value="normal">normal</option>
            <option value="admin">admin</option>
          </select>
        </label>
        <button type="button" class="primary-button" :disabled="saving" @click="createUser">
          {{ saving ? '创建中…' : '创建用户' }}
        </button>
      </div>
    </div>

    <div class="panel-block">
      <h3>用户列表</h3>
      <div class="table-scroll">
        <table class="data-table">
          <thead>
            <tr><th>ID</th><th>用户名</th><th>角色</th><th>状态</th><th>创建时间</th><th>更新时间</th><th>操作</th></tr>
          </thead>
          <tbody>
            <tr v-for="item in users" :key="item.id">
              <td>{{ item.id }}</td>
              <td>{{ item.username }} <span v-if="item.id === user.id" class="muted-text">（当前账号）</span></td>
              <td>
                <select class="text-input small-input" :value="item.role" @change="changeRole(item, $event.target.value)">
                  <option value="normal">normal</option>
                  <option value="admin">admin</option>
                </select>
              </td>
              <td>
                <span class="status-pill" :class="item.enabled ? 'indexed' : 'failed'">{{ item.enabled ? '启用' : '禁用' }}</span>
              </td>
              <td>{{ time(item.createdAt) }}</td>
              <td>{{ time(item.updatedAt) }}</td>
              <td class="action-cell">
                <button type="button" class="small-button" @click="resetPassword(item)">重置密码</button>
                <button type="button" class="small-button" :disabled="item.id === user.id" @click="toggleEnabled(item)">
                  {{ item.enabled ? '禁用' : '启用' }}
                </button>
                <button type="button" class="small-button danger-button" :disabled="item.id === user.id" @click="removeUser(item)">删除</button>
              </td>
            </tr>
            <tr v-if="!users.length"><td colspan="7" class="empty-cell">{{ loading ? '加载中…' : '暂无用户' }}</td></tr>
          </tbody>
        </table>
      </div>
    </div>
  </section>
</template>