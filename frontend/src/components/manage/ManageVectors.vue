<script setup>
import { onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import {
  ApiError,
  manageChunkStats,
  manageGetVectorSettings,
  manageIndexStatus,
  manageListChunks,
  manageListCorpora,
  manageStartIndex,
  manageUpdateVectorSettings,
} from '../../api/chat.js'

const corpora = ref([])
const selectedCorpusId = ref('')
const stats = ref(null)
const pageData = reactive({ items: [], total: 0, page: 1, size: 10 })
const filterStatus = ref('')
const keyword = ref('')
const job = ref(null)
const settings = ref(null)
const settingsForm = reactive({ m: 16, efConstruct: 100, efSearch: 128 })
const loading = ref(false)
const settingsLoading = ref(false)
const savingSettings = ref(false)
const error = ref('')
const message = ref('')
let pollTimer = null

function messageOf(err) {
  return err instanceof ApiError ? err.message : err?.message || '请求失败'
}

function stopPolling() {
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
}

function startPolling() {
  stopPolling()
  pollTimer = setInterval(async () => {
    if (!selectedCorpusId.value) return
    try {
      const current = await manageIndexStatus(Number(selectedCorpusId.value))
      job.value = current
      stats.value = await manageChunkStats(Number(selectedCorpusId.value))
      if (current.state !== 'RUNNING') {
        stopPolling()
        if (current.state === 'COMPLETED') {
          message.value = `向量化完成，本次处理 ${current.processed ?? 0} 条切片`
        } else if (current.state === 'FAILED') {
          error.value = `向量化失败：${current.errorMessage || '未知错误'}`
        }
        await loadChunks()
      }
    } catch {
      stopPolling()
    }
  }, 2000)
}

async function loadCorpora() {
  try {
    const list = await manageListCorpora()
    corpora.value = Array.isArray(list) ? list : []
    if (!selectedCorpusId.value && corpora.value.length) {
      selectedCorpusId.value = String(corpora.value[0].id)
    }
  } catch (err) {
    error.value = messageOf(err)
  }
}

async function loadChunks() {
  const corpusId = Number(selectedCorpusId.value)
  if (!corpusId) return
  try {
    const data = await manageListChunks(corpusId, {
      status: filterStatus.value,
      keyword: keyword.value.trim(),
      page: pageData.page,
      size: pageData.size,
    })
    pageData.items = data.items || []
    pageData.total = data.total || 0
    pageData.page = data.page || 1
    pageData.size = data.size || 10
  } catch (err) {
    error.value = messageOf(err)
  }
}

async function loadSelected() {
  const corpusId = Number(selectedCorpusId.value)
  if (!corpusId) return
  loading.value = true
  error.value = ''
  message.value = ''
  stopPolling()
  try {
    const [stat, currentJob] = await Promise.all([
      manageChunkStats(corpusId),
      manageIndexStatus(corpusId),
    ])
    stats.value = stat
    job.value = currentJob
    await loadChunks()
    if (currentJob.state === 'RUNNING') startPolling()
  } catch (err) {
    error.value = messageOf(err)
  } finally {
    loading.value = false
  }
}

async function loadSettings() {
  settingsLoading.value = true
  try {
    const data = await manageGetVectorSettings()
    settings.value = data
    settingsForm.m = data.m
    settingsForm.efConstruct = data.efConstruct
    settingsForm.efSearch = data.efSearch
  } catch (err) {
    error.value = messageOf(err)
  } finally {
    settingsLoading.value = false
  }
}

async function saveSettings() {
  savingSettings.value = true
  error.value = ''
  message.value = ''
  try {
    const data = await manageUpdateVectorSettings({
      m: Number(settingsForm.m),
      efConstruct: Number(settingsForm.efConstruct),
      efSearch: Number(settingsForm.efSearch),
    })
    settings.value = data
    message.value = 'HNSW 参数已保存'
  } catch (err) {
    error.value = messageOf(err)
  } finally {
    savingSettings.value = false
  }
}

async function startIndex(retryFailed) {
  const corpusId = Number(selectedCorpusId.value)
  if (!corpusId) return
  const tip = retryFailed
    ? '确认把该语料下 failed 切片重置为 pending 并重新向量化？'
    : '确认启动该语料 pending 切片的向量化任务？'
  if (!window.confirm(tip)) return
  error.value = ''
  message.value = ''
  try {
    job.value = await manageStartIndex(corpusId, retryFailed)
    message.value = '向量化任务已启动，正在后台执行'
    startPolling()
  } catch (err) {
    error.value = messageOf(err)
  }
}

function search(resetPage = true) {
  if (resetPage) pageData.page = 1
  loadChunks()
}

function changePage(delta) {
  const next = pageData.page + delta
  const maxPage = Math.max(1, Math.ceil(pageData.total / pageData.size))
  if (next < 1 || next > maxPage) return
  pageData.page = next
  loadChunks()
}

watch(selectedCorpusId, () => {
  pageData.page = 1
  filterStatus.value = ''
  keyword.value = ''
  loadSelected()
})

onMounted(async () => {
  await Promise.all([loadCorpora(), loadSettings()])
  if (selectedCorpusId.value) await loadSelected()
})

onBeforeUnmount(stopPolling)
</script>

<template>
  <section class="manage-panel">
    <div class="panel-head">
      <div>
        <h2>向量管理</h2>
        <p>查看切片与向量化状态、后台向量化入库、重试失败切片，以及调整集合的 HNSW 参数。</p>
      </div>
      <button type="button" class="secondary-button" :disabled="loading || !selectedCorpusId" @click="loadSelected">刷新当前语料</button>
    </div>

    <p v-if="error" class="form-error">{{ error }}</p>
    <p v-if="message" class="success-text">{{ message }}</p>

    <div class="panel-block">
      <div class="inline-form">
        <label class="form-field compact-field">
          <span>选择语料</span>
          <select v-model="selectedCorpusId" class="text-input">
            <option value="" disabled>请选择语料</option>
            <option v-for="corpus in corpora" :key="corpus.id" :value="String(corpus.id)">
              #{{ corpus.id }} {{ corpus.name }}（{{ corpus.chunkCount }} 片）
            </option>
          </select>
        </label>
      </div>

      <template v-if="stats">
        <div class="stat-grid compact-stats">
          <div class="stat-card"><span>切片总数</span><strong>{{ stats.total }}</strong></div>
          <div class="stat-card"><span>pending</span><strong>{{ stats.pending }}</strong></div>
          <div class="stat-card"><span>indexed</span><strong>{{ stats.indexed }}</strong></div>
          <div class="stat-card"><span>failed</span><strong>{{ stats.failed }}</strong></div>
        </div>
      </template>

      <div class="inline-form">
        <button type="button" class="primary-button" :disabled="!selectedCorpusId || job?.state === 'RUNNING'" @click="startIndex(false)">
          {{ job?.state === 'RUNNING' ? '向量化进行中…' : '向量化 pending 切片' }}
        </button>
        <button type="button" class="secondary-button" :disabled="!selectedCorpusId || job?.state === 'RUNNING'" @click="startIndex(true)">
          重试 failed 切片
        </button>
      </div>

      <p v-if="job && job.state !== 'IDLE'" class="muted-text">
        任务状态：<span class="status-pill" :class="job.state?.toLowerCase()">{{ job.state }}</span>
        <span v-if="job.processed != null"> · 已处理 {{ job.processed }}<span v-if="job.expected != null"> / 预期 {{ job.expected }}</span></span>
        <span v-if="job.errorMessage"> · {{ job.errorMessage }}</span>
      </p>
    </div>

    <div class="panel-block">
      <div class="panel-block-head">
        <h3>切片列表</h3>
        <div class="inline-form small-controls">
          <select v-model="filterStatus" class="text-input small-input">
            <option value="">全部状态</option>
            <option value="pending">pending</option>
            <option value="indexed">indexed</option>
            <option value="failed">failed</option>
          </select>
          <input v-model="keyword" class="text-input small-input" placeholder="按切片正文搜索" @keydown.enter="search()" />
          <button type="button" class="small-button" :disabled="!selectedCorpusId" @click="search()">查询</button>
        </div>
      </div>

      <div class="table-scroll">
        <table class="data-table">
          <thead>
            <tr><th>ID</th><th>序号</th><th>正文</th><th>发言人</th><th>Token</th><th>状态</th><th>Qdrant Point ID</th></tr>
          </thead>
          <tbody>
            <tr v-for="chunk in pageData.items" :key="chunk.id">
              <td>{{ chunk.id }}</td>
              <td>{{ chunk.chunkIndex }}</td>
              <td class="text-cell">
                <details>
                  <summary>{{ chunk.text.slice(0, 100) }}{{ chunk.text.length > 100 ? '…' : '' }}</summary>
                  <pre class="chunk-text">{{ chunk.text }}</pre>
                </details>
              </td>
              <td>{{ chunk.speakers.join('、') || '-' }}</td>
              <td>{{ chunk.tokenCount }}</td>
              <td><span class="status-pill" :class="chunk.embeddingStatus">{{ chunk.embeddingStatus }}</span></td>
              <td class="mono-cell">{{ chunk.qdrantPointId || '-' }}</td>
            </tr>
            <tr v-if="!pageData.items.length"><td colspan="7" class="empty-cell">{{ loading ? '加载中…' : '暂无切片' }}</td></tr>
          </tbody>
        </table>
      </div>

      <div class="pagination">
        <button type="button" class="small-button" :disabled="pageData.page <= 1" @click="changePage(-1)">上一页</button>
        <span>第 {{ pageData.page }} 页 · 共 {{ pageData.total }} 条</span>
        <button type="button" class="small-button" :disabled="pageData.page * pageData.size >= pageData.total" @click="changePage(1)">下一页</button>
      </div>
    </div>

    <div class="panel-block">
      <h3>HNSW 索引参数</h3>
      <div v-if="settingsLoading" class="muted-text">正在读取参数…</div>
      <div v-else class="inline-form settings-form">
        <label class="form-field compact-field">
          <span>m（每层连接数，4-64）</span>
          <input v-model.number="settingsForm.m" type="number" min="4" max="64" class="text-input" />
        </label>
        <label class="form-field compact-field">
          <span>ef_construct（4-1000）</span>
          <input v-model.number="settingsForm.efConstruct" type="number" min="4" max="1000" class="text-input" />
        </label>
        <label class="form-field compact-field">
          <span>ef_search（4-1000）</span>
          <input v-model.number="settingsForm.efSearch" type="number" min="4" max="1000" class="text-input" />
        </label>
        <button type="button" class="primary-button" :disabled="savingSettings" @click="saveSettings">
          {{ savingSettings ? '保存中…' : '保存参数' }}
        </button>
      </div>
      <p class="muted-text">保存时先调用 Qdrant 更新集合的 m / ef_construct（索引重建可能需要一点时间），成功后再持久化到 runtime_config。</p>
      <p v-if="settings?.note" class="muted-text">{{ settings.note }}</p>
    </div>
  </section>
</template>