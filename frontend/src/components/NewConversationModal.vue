<script setup>
import { reactive, ref, watch } from 'vue'

const props = defineProps({
  visible: { type: Boolean, default: false },
  defaultUserId: { type: [String, Number], default: '1' },
  defaultCorpusId: { type: [String, Number], default: '' },
  loading: { type: Boolean, default: false },
  error: { type: String, default: '' },
})

const emit = defineEmits(['close', 'submit'])

const form = reactive({
  userId: '',
  corpusId: '',
  personaSender: '',
  title: '',
})
const localError = ref('')

watch(
  () => props.visible,
  (visible) => {
    if (visible) {
      form.userId = String(props.defaultUserId ?? '')
      form.corpusId = String(props.defaultCorpusId ?? '')
      form.personaSender = ''
      form.title = ''
      localError.value = ''
    }
  },
  { immediate: true },
)

function close() {
  if (props.loading) return
  emit('close')
}

function submit() {
  localError.value = ''
  const userId = Number(form.userId)
  const corpusId = Number(form.corpusId)
  if (!Number.isInteger(userId) || userId <= 0) {
    localError.value = '用户 ID 必须是大于 0 的整数'
    return
  }
  if (Number.isNaN(corpusId) || !Number.isInteger(corpusId) || corpusId <= 0) {
    localError.value = '语料 ID 必须是大于 0 的整数'
    return
  }
  if (form.personaSender.length > 128) {
    localError.value = '虚拟群友名称不能超过 128 个字符'
    return
  }
  if (form.title.length > 128) {
    localError.value = '会话标题不能超过 128 个字符'
    return
  }
  emit('submit', {
    userId,
    corpusId,
    personaSender: form.personaSender.trim() || null,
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
          <p>选择一个语料库和要模拟的群友，开始 RAG 问答。</p>
        </div>
        <button type="button" class="modal-close" :disabled="loading" @click="close">×</button>
      </div>

      <div class="form-grid">
        <label class="form-field">
          <span>用户 ID <em>*</em></span>
          <input v-model="form.userId" class="text-input" inputmode="numeric" placeholder="例如 1" />
          <small>登录功能接入前先手填，会话会挂到这个用户下。</small>
        </label>

        <label class="form-field">
          <span>语料 ID <em>*</em></span>
          <input v-model="form.corpusId" class="text-input" inputmode="numeric" placeholder="例如 1" />
          <small>对应 manage 端已导入的语料；管理端接入前先手填 ID。</small>
        </label>

        <label class="form-field">
          <span>虚拟群友（可选）</span>
          <input v-model="form.personaSender" class="text-input" maxlength="128" placeholder="例如 张三" />
          <small>后续用于人设限制；当前先记录到会话元数据里。</small>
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