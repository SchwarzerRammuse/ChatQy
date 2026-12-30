<script setup>
import { reactive, ref, watch } from 'vue'

const props = defineProps({
  visible: { type: Boolean, default: false },
  members: { type: Array, default: () => [] },
  loading: { type: Boolean, default: false },
  error: { type: String, default: '' },
})

const emit = defineEmits(['close', 'submit'])

const form = reactive({
  personaMemberId: '',
  title: '',
})
const localError = ref('')

watch(
  () => props.visible,
  (visible) => {
    if (!visible) return
    form.personaMemberId = ''
    form.title = ''
    localError.value = ''
  },
  { immediate: true },
)

function close() {
  if (props.loading) return
  emit('close')
}

function submit() {
  localError.value = ''
  if (form.title.length > 128) {
    localError.value = '会话标题不能超过 128 个字符'
    return
  }
  let personaMemberId = null
  if (form.personaMemberId !== '') {
    const parsed = Number(form.personaMemberId)
    if (!Number.isInteger(parsed) || parsed <= 0) {
      localError.value = '请选择一个有效的虚拟群友'
      return
    }
    personaMemberId = parsed
  }
  emit('submit', {
    personaMemberId,
    title: form.title.trim() || null,
  })
}
</script>

<template>
  <div v-if="visible" class="modal-backdrop" @click.self="close">
    <form class="modal-card" @submit.prevent="submit">
      <div class="modal-header">
        <div>
          <h2>新建会话</h2>
          <p>所有语料已统一为一个知识库，选择一个虚拟群友（或通用问答）即可开始聊天。</p>
        </div>
        <button type="button" class="modal-close" :disabled="loading" @click="close">×</button>
      </div>

      <div v-if="!members.length" class="empty-hint">
        暂无已配置的虚拟群友。请管理员先在「管理后台 → 群友管理」创建群友，并把语料里的发言人昵称映射到该群友；
        也可以直接创建通用问答会话。
      </div>

      <div class="form-grid">
        <label class="form-field">
          <span>虚拟群友（可选）</span>
          <select v-model="form.personaMemberId" class="text-input" :disabled="loading || !members.length">
            <option value="">通用群聊（不限定人设）</option>
            <option v-for="member in members" :key="member.id" :value="String(member.id)">
              {{ member.name }}（{{ member.speakerCount }} 个发言人昵称）
            </option>
          </select>
          <small>人设只影响回答口吻，不会限定检索范围；所有已入库语料都会一起参与召回。</small>
        </label>

        <label class="form-field">
          <span>会话标题（可选）</span>
          <input v-model="form.title" class="text-input" maxlength="128" placeholder="留空则用第一句提问作为标题" />
        </label>
      </div>

      <p v-if="localError || error" class="form-error">{{ localError || error }}</p>

      <div class="modal-actions">
        <button type="button" class="secondary-button" :disabled="loading" @click="close">取消</button>
        <button type="submit" class="primary-button" :disabled="loading">
          {{ loading ? '创建中…' : '创建会话' }}
        </button>
      </div>
    </form>
  </div>
</template>