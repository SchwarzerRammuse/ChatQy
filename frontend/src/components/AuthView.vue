<script setup>
import { reactive, ref } from 'vue'
import { ApiError, login, register, setAuthToken } from '../api/chat.js'

const emit = defineEmits(['authenticated'])

const mode = ref('login')
const loading = ref(false)
const error = ref('')
const form = reactive({
  username: '',
  password: '',
  confirmPassword: '',
})

function switchMode(next) {
  if (loading.value) return
  mode.value = next
  error.value = ''
  form.password = ''
  form.confirmPassword = ''
}

function messageOf(err) {
  if (err instanceof ApiError) return err.message
  return err?.message || '请求失败，请稍后重试'
}

async function submit() {
  error.value = ''
  const username = form.username.trim()
  const password = form.password
  if (!username || !password) {
    error.value = '请输入用户名和密码'
    return
  }
  if (mode.value === 'register' && password !== form.confirmPassword) {
    error.value = '两次输入的密码不一致'
    return
  }
  loading.value = true
  try {
    const session =
      mode.value === 'login'
        ? await login(username, password)
        : await register(username, password)
    setAuthToken(session.token)
    emit('authenticated', session)
  } catch (err) {
    error.value = messageOf(err)
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="auth-page">
    <div class="auth-card">
      <div class="auth-brand">
        <div class="brand-logo">Q</div>
        <div>
          <div class="brand-title">ChatQy</div>
          <div class="brand-subtitle">群聊知识库 · 群友模拟器</div>
        </div>
      </div>

      <div class="auth-tabs">
        <button type="button" class="auth-tab" :class="{ active: mode === 'login' }" :disabled="loading" @click="switchMode('login')">
          登录
        </button>
        <button type="button" class="auth-tab" :class="{ active: mode === 'register' }" :disabled="loading" @click="switchMode('register')">
          注册
        </button>
      </div>

      <form class="auth-form" @submit.prevent="submit">
        <label class="form-field">
          <span>用户名</span>
          <input
            v-model="form.username"
            class="text-input"
            maxlength="32"
            autocomplete="username"
            placeholder="3-32 位中文、字母、数字、下划线或连字符"
            :disabled="loading"
          />
        </label>
        <label class="form-field">
          <span>密码</span>
          <input
            v-model="form.password"
            class="text-input"
            type="password"
            maxlength="128"
            :autocomplete="mode === 'login' ? 'current-password' : 'new-password'"
            placeholder="至少 6 位"
            :disabled="loading"
          />
        </label>
        <label v-if="mode === 'register'" class="form-field">
          <span>确认密码</span>
          <input
            v-model="form.confirmPassword"
            class="text-input"
            type="password"
            maxlength="128"
            autocomplete="new-password"
            placeholder="再次输入密码"
            :disabled="loading"
          />
        </label>

        <p v-if="error" class="form-error">{{ error }}</p>

        <button type="submit" class="primary-button auth-submit" :disabled="loading">
          {{ loading ? '请稍候…' : mode === 'login' ? '登录' : '注册并登录' }}
        </button>
      </form>

      <p class="auth-hint">
        普通用户只能看到自己的会话；管理后台入口仅管理员账号可见。首次启动的引导管理员账号与密码见 README。
      </p>
    </div>
  </div>
</template>