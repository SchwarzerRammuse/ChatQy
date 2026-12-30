<script setup>
import { reactive, ref, watch } from 'vue'

const props = defineProps({
  visible: { type: Boolean, default: false },
  corpora: { type: Array, default: () => [] },
  speakers: { type: Array, default: () => [] },
  loadingSpeakers: { type: Boolean, default: false },
  defaultCorpusId: { type: [String, Number], default: '' },
  loading: { type: Boolean, default: false },
  error: { type: String, default: '' },
})

const emit = defineEmits(['close', 'submit', 'load-speakers'])

const form = reactive({
  corpusId: '',
  personaSender: '',
  title: '',
})
const localError = ref('')

function pickDefaultCorpus() {
  const saved = String(props.defaultCorpusId ?? '')
  if (props.corpora.some((item) => String(item.id) === saved)) {
    return saved
  }
  return props.corpora.length ? String(props.corpora[0].id) : ''
}

watch(
  () => props.visible,
  (visible) => {
    if (!visible) return
    form.corpusId = pickDefaultCorpus()
    form.personaSender = ''
    form.title = ''
    localError.value = ''
    if (form.corpusId) {
      emit('load-speakers', Number(form.corpusId))
    }
  },
  { immediate: true },
)

watch(
  () => form.corpusId,
  (corpusId) => {
    form.personaSender = ''
    if (props.visible && corpusId) {
      emit('load-speakers', Number(corpusId))
    }
  },
)

watch(
  () => props.corpora.map((item) => item.id).join(','),
  () => {
    if (props.visible && !form.corpusId) {
      form.corpusId = pickDefaultCorpus()
    }
  },
)

function close() {
  if (props.loading) return
  emit('close')
}

function submit() {
  localError.value = ''
  const corpusId = Number(form.corpusId)
  if (!Number.isInteger(corpusId) || corpusId <= 0) {
    localError.value = '请先选择一个语料库'
    return
  }
  if (form.title.length > 128) {
    localError.value = '会话标题不能超过 128 个字符'
    return
  }
  emit('submit', {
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
          <p>选择语料库和要模拟的群友，开始带引用的 RAG 问答。</p>
        </div>
        <button type="button" class="modal-close" :disabled="loading" @click="close">×</button>
      </div>

      <div v-if="!corpora.length" class="empty-hint">
        暂无可用语料。请先由管理员在「管理后台 → 语料管理」上传并导入 Markdown 群聊记录。
      </div>

      <div v-else class="form-grid">
        <label class="form-field form-field-full">
          <span>语料库 <em>*</em></span>
          <select v-model="form.corpusId" class="text-input" :disabled="loading">
            <option v-for="item in corpora" :key="item.id" :value="String(item.id)">
              {{ item.name }}（{{ item.platform }} · {{ item.chunkCount }} 片）
            </option>
          </select>
          <small>仅显示已成功导入的语料。</small>
        </label>

        <label class="form-field">
          <span>虚拟群友（可选）</span>
          <select v-model="form.personaSender" class="text-input" :disabled="loading || loadingSpeakers">
            <option value="">{{ loadingSpeakers ? '正在加载群友…' : '通用群聊（不限定人设）' }}</option>
            <option v-for="speaker in speakers" :key="speaker.sender" :value="speaker.sender">
              {{ speaker.sender }}（{{ speaker.messageCount }} 条）
            </option>
          </select>
          <small>选定后，回答会以该群友的第一人称口吻生成，但仍只依据聊天记录。</small>
        </label>

        <label class="form-field">
          <span>会话标题（可选）</span>
          <input v-model="form.title" class="text-input" maxlength="128" placeholder="留空则用第一句提问作为标题" />
        </label>
      </div>

      <p v-if="localError || error" class="form-error">{{ localError || error }}</p>

      <div class="modal-actions">
        <button type="button" class="secondary-button" :disabled="loading" @click="close">取消</button>
        <button type="submit" class="primary-button" :disabled="loading || !corpora.length">
          {{ loading ? '创建中…' : '创建会话' }}
        </button>
      </div>
    </form>
  </div>
</template>