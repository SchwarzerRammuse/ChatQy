<script setup>
import { onMounted, ref } from 'vue'
import {
  ApiError,
  downloadCorpusFile,
  manageDeleteCorpus,
  manageListCorpora,
  manageUploadCorpus,
} from '../../api/chat.js'

const corpora = ref([])
const loading = ref(false)
const uploading = ref(false)
const error = ref('')
const message = ref('')
const selectedFile = ref(null)
const fileInput = ref(null)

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
    const list = await manageListCorpora()
    corpora.value = Array.isArray(list) ? list : []
  } catch (err) {
    error.value = messageOf(err)
  } finally {
    loading.value = false
  }
}

function onFileChange(event) {
  selectedFile.value = event.target.files?.[0] || null
  message.value = ''
}

async function upload() {
  if (!selectedFile.value) {
    error.value = '请先选择一个 .md 或 .markdown 文件'
    return
  }
  uploading.value = true
  error.value = ''
  message.value = ''
  try {
    const response = await manageUploadCorpus(selectedFile.value)
    message.value = `导入成功：${response.result.parsedMessageCount} 条消息，${response.result.chunkCount} 个切片，语料 #${response.corpus.id}「${response.corpus.name}」。`
    selectedFile.value = null
    if (fileInput.value) fileInput.value.value = ''
    await load()
  } catch (err) {
    error.value = messageOf(err)
  } finally {
    uploading.value = false
  }
}

async function exportCorpus(corpus) {
  error.value = ''
  try {
    const { blob, filename } = await downloadCorpusFile(corpus.id)
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = filename
    document.body.appendChild(link)
    link.click()
    link.remove()
    URL.revokeObjectURL(url)
  } catch (err) {
    error.value = messageOf(err)
  }
}

async function removeCorpus(corpus) {
  if (!window.confirm(`确认删除语料「${corpus.name}」(#${corpus.id}) 吗？\n将同时删除其消息、切片、Qdrant 向量点、会话与聊天记录、评测问题，且不可恢复。`)) return
  error.value = ''
  try {
    await manageDeleteCorpus(corpus.id)
    message.value = `已删除语料 #${corpus.id}`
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
        <h2>语料管理</h2>
        <p>上传 Markdown 群聊记录并导入 MySQL；原始文件保存在部署目录的 source 文件夹，可导出原文件或删除整份语料。</p>
      </div>
      <button type="button" class="secondary-button" :disabled="loading" @click="load">刷新列表</button>
    </div>

    <div class="panel-block upload-box">
      <h3>上传并导入</h3>
      <div class="inline-form">
        <input ref="fileInput" type="file" accept=".md,.markdown,text/markdown" :disabled="uploading" @change="onFileChange" />
        <button type="button" class="primary-button" :disabled="uploading || !selectedFile" @click="upload">
          {{ uploading ? '解析导入中…' : '上传并导入' }}
        </button>
      </div>
      <p class="muted-text">导入只完成解析、切片和写 MySQL；向量化请到「向量管理」启动异步任务，或使用向量管理中的语料操作。</p>
      <p v-if="message" class="success-text">{{ message }}</p>
      <p v-if="error" class="form-error">{{ error }}</p>
    </div>

    <div class="panel-block">
      <h3>已导入语料</h3>
      <div class="table-scroll">
        <table class="data-table">
          <thead>
            <tr>
              <th>ID</th><th>名称</th><th>平台 / 类型</th><th>消息数</th><th>切片数</th><th>向量化进度</th><th>状态</th><th>创建时间</th><th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="corpus in corpora" :key="corpus.id">
              <td>{{ corpus.id }}</td>
              <td>
                <strong>{{ corpus.name }}</strong>
                <div class="cell-sub">{{ corpus.relativePath }}</div>
              </td>
              <td>{{ corpus.platform }} / {{ corpus.chatType }}</td>
              <td>{{ corpus.parsedMessageCount }}</td>
              <td>{{ corpus.chunkCount }}</td>
              <td>
                {{ corpus.chunkStats.indexed }} / {{ corpus.chunkStats.total }}
                <div class="cell-sub">
                  pending {{ corpus.chunkStats.pending }} · failed {{ corpus.chunkStats.failed }}
                </div>
              </td>
              <td><span class="status-pill" :class="corpus.status">{{ corpus.status }}</span></td>
              <td>{{ time(corpus.createdAt) }}</td>
              <td class="action-cell">
                <button type="button" class="small-button" @click="exportCorpus(corpus)">导出原文件</button>
                <button type="button" class="small-button danger-button" @click="removeCorpus(corpus)">删除</button>
              </td>
            </tr>
            <tr v-if="!corpora.length">
              <td colspan="9" class="empty-cell">{{ loading ? '正在加载…' : '还没有语料，请先上传群聊 Markdown 文件' }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>
  </section>
</template>