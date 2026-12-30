<script setup>
import { onMounted, reactive, ref, watch } from 'vue'
import {
  ApiError,
  manageCreateQuestion,
  manageDeleteQuestion,
  manageLatestEvaluation,
  manageListChunks,
  manageListCorpora,
  manageListQuestions,
  manageRunEvaluation,
  manageRunQuestion,
  manageUpdateQuestion,
} from '../../api/chat.js'

const corpora = ref([])
const filterCorpusId = ref('')
const questions = ref([])
const latest = ref(null)
const chunkPreview = ref([])
const form = reactive({
  corpusId: '',
  question: '',
  expectedText: '',
})
const editingId = ref(null)
const batchResult = ref(null)
const running = ref(false)
const saving = ref(false)
const loading = ref(false)
const error = ref('')
const message = ref('')

function messageOf(err) {
  return err instanceof ApiError ? err.message : err?.message || '请求失败'
}

function parseIds(text) {
  return String(text || '')
    .split(/[\s,，;；]+/)
    .map((item) => Number(item.trim()))
    .filter((item) => Number.isInteger(item) && item > 0)
}

async function loadCorpora() {
  try {
    const list = await manageListCorpora()
    corpora.value = Array.isArray(list) ? list : []
    if (!form.corpusId && corpora.value.length) {
      form.corpusId = String(corpora.value[0].id)
    }
  } catch (err) {
    error.value = messageOf(err)
  }
}

async function loadQuestions() {
  loading.value = true
  error.value = ''
  try {
    const corpusId = filterCorpusId.value ? Number(filterCorpusId.value) : undefined
    const list = await manageListQuestions(corpusId)
    questions.value = Array.isArray(list) ? list : []
  } catch (err) {
    error.value = messageOf(err)
  } finally {
    loading.value = false
  }
}

async function loadLatest() {
  try {
    latest.value = await manageLatestEvaluation()
  } catch {
    latest.value = null
  }
}

async function loadChunkPreview() {
  const corpusId = Number(form.corpusId)
  chunkPreview.value = []
  if (!corpusId) return
  try {
    const data = await manageListChunks(corpusId, { page: 1, size: 50 })
    chunkPreview.value = data.items || []
  } catch {
    chunkPreview.value = []
  }
}

async function refreshAll() {
  await Promise.all([loadQuestions(), loadLatest()])
  await loadChunkPreview()
}

function addChunkId(chunkId) {
  const ids = parseIds(form.expectedText)
  if (ids.includes(chunkId)) {
    message.value = `切片 #${chunkId} 已在期望列表中`
    return
  }
  ids.push(chunkId)
  form.expectedText = ids.join(', ')
}

function resetForm() {
  editingId.value = null
  form.question = ''
  form.expectedText = ''
  if (corpora.value.length && !form.corpusId) {
    form.corpusId = String(corpora.value[0].id)
  }
}

function editQuestion(item) {
  editingId.value = item.id
  form.corpusId = String(item.corpusId)
  form.question = item.question
  form.expectedText = (item.expectedChunkIds || []).join(', ')
  window.scrollTo({ top: 0, behavior: 'smooth' })
  loadChunkPreview()
}

async function saveQuestion() {
  error.value = ''
  message.value = ''
  const corpusId = Number(form.corpusId)
  const question = form.question.trim()
  const expectedChunkIds = parseIds(form.expectedText)
  if (!corpusId) {
    error.value = '请选择语料'
    return
  }
  if (!question) {
    error.value = '请输入测试问题'
    return
  }
  if (!expectedChunkIds.length) {
    error.value = '请至少填写或点击添加一个期望命中的切片 ID'
    return
  }
  saving.value = true
  try {
    if (editingId.value) {
      await manageUpdateQuestion(editingId.value, { question, expectedChunkIds })
      message.value = `已更新测试问题 #${editingId.value}`
    } else {
      const created = await manageCreateQuestion({ corpusId, question, expectedChunkIds })
      message.value = `已创建测试问题 #${created.id}`
    }
    resetForm()
    await loadQuestions()
  } catch (err) {
    error.value = messageOf(err)
  } finally {
    saving.value = false
  }
}

async function removeQuestion(item) {
  if (!window.confirm(`确认删除测试问题 #${item.id} 及其评测记录吗？`)) return
  error.value = ''
  try {
    await manageDeleteQuestion(item.id)
    message.value = `已删除测试问题 #${item.id}`
    await loadQuestions()
  } catch (err) {
    error.value = messageOf(err)
  }
}

async function runOne(item) {
  running.value = true
  error.value = ''
  message.value = ''
  try {
    const result = await manageRunQuestion(item.id)
    batchResult.value = {
      batchId: '(单题运行)',
      questionCount: 1,
      params: null,
      aggregates: [],
      results: [result],
    }
    message.value = `问题 #${item.id} 评测完成`
    await loadLatest()
  } catch (err) {
    error.value = messageOf(err)
  } finally {
    running.value = false
  }
}

async function runAll() {
  const corpusId = filterCorpusId.value ? Number(filterCorpusId.value) : undefined
  const tip = corpusId
    ? `确认对语料 #${corpusId} 下全部测试问题执行「向量召回 + rerank」批量评测吗？`
    : '确认对全部语料的测试问题执行「向量召回 + rerank」批量评测吗？'
  if (!window.confirm(tip)) return
  running.value = true
  error.value = ''
  message.value = ''
  try {
    const result = await manageRunEvaluation(corpusId ? { corpusId } : {})
    batchResult.value = result
    message.value = `批量评测完成，共 ${result.questionCount} 题`
    await loadLatest()
  } catch (err) {
    error.value = messageOf(err)
  } finally {
    running.value = false
  }
}

watch(filterCorpusId, () => {
  loadQuestions()
})

watch(
  () => form.corpusId,
  () => {
    if (!editingId.value) loadChunkPreview()
  },
)

onMounted(async () => {
  await loadCorpora()
  if (form.corpusId) await loadChunkPreview()
  await Promise.all([loadQuestions(), loadLatest()])
})
</script>

<template>
  <section class="manage-panel">
    <div class="panel-head">
      <div>
        <h2>测试评测</h2>
        <p>人工为问题标记期望命中的切片，运行「向量召回 candidateTopK + rerank topN」，计算 hit / recall / mrr（k = 1, 3, 5）。</p>
      </div>
      <button type="button" class="secondary-button" :disabled="loading" @click="refreshAll">刷新</button>
    </div>

    <p v-if="error" class="form-error">{{ error }}</p>
    <p v-if="message" class="success-text">{{ message }}</p>

    <div class="panel-block">
      <h3>最近一次批量评测汇总</h3>
      <p v-if="!latest?.batchId" class="muted-text">还没有评测记录</p>
      <table v-else class="data-table">
        <thead><tr><th>k</th><th>平均 hit@k</th><th>平均 recall@k</th><th>平均 mrr@k</th><th>题目数</th></tr></thead>
        <tbody>
          <tr v-for="item in latest.aggregates" :key="item.k">
            <td>{{ item.k }}</td>
            <td>{{ item.hit.toFixed(4) }}</td>
            <td>{{ item.recall.toFixed(4) }}</td>
            <td>{{ item.mrr.toFixed(4) }}</td>
            <td>{{ item.questions }}</td>
          </tr>
        </tbody>
      </table>
      <p v-if="latest?.batchId" class="muted-text">
        批次 {{ latest.batchId }} · {{ latest.questionCount }} 题 · {{ latest.finishedAt ? String(latest.finishedAt).replace('T', ' ').slice(0, 19) : '' }}
      </p>
    </div>

    <div class="panel-block">
      <h3>{{ editingId ? `编辑测试问题 #${editingId}` : '新建测试问题' }}</h3>
      <div class="form-grid">
        <label class="form-field">
          <span>语料 <em>*</em></span>
          <select v-model="form.corpusId" class="text-input" :disabled="Boolean(editingId)">
            <option v-for="corpus in corpora" :key="corpus.id" :value="String(corpus.id)">
              #{{ corpus.id }} {{ corpus.name }}
            </option>
          </select>
        </label>
        <label class="form-field">
          <span>期望命中的切片 ID（逗号或空格分隔） <em>*</em></span>
          <input v-model="form.expectedText" class="text-input" placeholder="例如 12, 35" />
          <small>期望切片必须属于所选语料；可在下方切片预览中点击「设为期望」快速加入。</small>
        </label>
        <label class="form-field form-field-full">
          <span>测试问题 <em>*</em></span>
          <textarea v-model="form.question" class="text-input text-area" rows="2" maxlength="2000" placeholder="输入一个希望从该语料中检索到答案的问题"></textarea>
        </label>
      </div>
      <div class="inline-form">
        <button type="button" class="primary-button" :disabled="saving" @click="saveQuestion">
          {{ saving ? '保存中…' : editingId ? '保存修改' : '创建问题' }}
        </button>
        <button v-if="editingId" type="button" class="secondary-button" :disabled="saving" @click="resetForm">取消编辑</button>
      </div>
    </div>

    <div class="panel-block">
      <h3>本语料前 50 个切片预览（辅助选择期望 ID）</h3>
      <div class="table-scroll short-scroll">
        <table class="data-table">
          <thead><tr><th>切片 ID</th><th>序号</th><th>正文</th><th></th></tr></thead>
          <tbody>
            <tr v-for="chunk in chunkPreview" :key="chunk.id">
              <td>{{ chunk.id }}</td>
              <td>{{ chunk.chunkIndex }}</td>
              <td class="text-cell">{{ chunk.text.slice(0, 120) }}{{ chunk.text.length > 120 ? '…' : '' }}</td>
              <td><button type="button" class="small-button" @click="addChunkId(chunk.id)">设为期望</button></td>
            </tr>
            <tr v-if="!chunkPreview.length"><td colspan="4" class="empty-cell">该语料暂无切片</td></tr>
          </tbody>
        </table>
      </div>
    </div>

    <div class="panel-block">
      <div class="panel-block-head">
        <h3>测试问题列表</h3>
        <div class="inline-form small-controls">
          <select v-model="filterCorpusId" class="text-input small-input">
            <option value="">全部语料</option>
            <option v-for="corpus in corpora" :key="corpus.id" :value="String(corpus.id)">
              #{{ corpus.id }} {{ corpus.name }}
            </option>
          </select>
          <button type="button" class="primary-button" :disabled="running || loading" @click="runAll">
            {{ running ? '评测运行中…' : '批量评测当前筛选' }}
          </button>
        </div>
      </div>
      <div class="table-scroll">
        <table class="data-table">
          <thead><tr><th>ID</th><th>语料</th><th>问题</th><th>期望切片</th><th>操作</th></tr></thead>
          <tbody>
            <tr v-for="item in questions" :key="item.id">
              <td>{{ item.id }}</td>
              <td>#{{ item.corpusId }}</td>
              <td class="text-cell">{{ item.question }}</td>
              <td>{{ item.expectedChunkIds.join(', ') }}</td>
              <td class="action-cell">
                <button type="button" class="small-button" :disabled="running" @click="runOne(item)">运行</button>
                <button type="button" class="small-button" :disabled="running" @click="editQuestion(item)">编辑</button>
                <button type="button" class="small-button danger-button" :disabled="running" @click="removeQuestion(item)">删除</button>
              </td>
            </tr>
            <tr v-if="!questions.length"><td colspan="5" class="empty-cell">{{ loading ? '加载中…' : '还没有测试问题' }}</td></tr>
          </tbody>
        </table>
      </div>
    </div>

    <div v-if="batchResult" class="panel-block">
      <h3>本次评测结果 · {{ batchResult.questionCount }} 题</h3>
      <div v-if="batchResult.aggregates?.length" class="table-scroll">
        <table class="data-table">
          <thead><tr><th>k</th><th>平均 hit</th><th>平均 recall</th><th>平均 mrr</th></tr></thead>
          <tbody>
            <tr v-for="item in batchResult.aggregates" :key="item.k">
              <td>{{ item.k }}</td><td>{{ item.hit.toFixed(4) }}</td><td>{{ item.recall.toFixed(4) }}</td><td>{{ item.mrr.toFixed(4) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <div class="table-scroll">
        <table class="data-table">
          <thead><tr><th>问题 ID</th><th>问题</th><th>各 k 指标</th><th>期望切片</th><th>检索排名（前 topN）</th></tr></thead>
          <tbody>
            <tr v-for="result in batchResult.results" :key="`${result.runId}-${result.questionId}`">
              <td>{{ result.questionId }}</td>
              <td class="text-cell">{{ result.question }}</td>
              <td class="text-cell">
                <div v-for="metric in result.metrics" :key="metric.k">
                  k={{ metric.k }}: hit={{ metric.hit.toFixed(2) }} / recall={{ metric.recall.toFixed(2) }} / mrr={{ metric.mrr.toFixed(2) }}
                </div>
              </td>
              <td>{{ result.expectedChunkIds.join(', ') }}</td>
              <td class="text-cell">
                <div v-for="item in result.retrieved" :key="item.rank" class="retrieved-item">
                  #{{ item.rank }} 切片 {{ item.chunkId }}
                  <span v-if="result.expectedChunkIds.includes(item.chunkId)" class="hit-badge">命中</span>
                  <span>（rerank {{ item.rerankScore?.toFixed?.(4) ?? item.rerankScore }} / 向量 {{ item.vectorScore?.toFixed?.(4) ?? item.vectorScore }}）</span>
                </div>
                <div v-if="!result.retrieved.length" class="muted-text">无召回结果</div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>
  </section>
</template>