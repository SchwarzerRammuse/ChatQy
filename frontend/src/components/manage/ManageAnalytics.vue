<script setup>
import { onMounted, ref } from 'vue'
import {
  ApiError,
  manageConversationMessages,
  manageConversations,
  manageLatestEvaluation,
  manageOverview,
  manageTokensByDay,
  manageTokensByModel,
  manageTokensByUser,
} from '../../api/chat.js'

const overview = ref(null)
const latestEvaluation = ref(null)
const tokensByDay = ref([])
const tokensByUser = ref([])
const tokensByModel = ref([])
const conversations = ref([])
const selectedConversation = ref(null)
const selectedMessages = ref([])
const loadingMessages = ref(false)
const loading = ref(false)
const error = ref('')

function messageOf(err) {
  return err instanceof ApiError ? err.message : err?.message || '加载失败'
}

function num(value) {
  return Number(value || 0).toLocaleString('zh-CN')
}

function time(value) {
  return value ? String(value).replace('T', ' ').slice(0, 19) : '-'
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [ov, latest, day, user, model, conv] = await Promise.all([
      manageOverview(),
      manageLatestEvaluation(),
      manageTokensByDay(30),
      manageTokensByUser(),
      manageTokensByModel(),
      manageConversations(100),
    ])
    overview.value = ov
    latestEvaluation.value = latest
    tokensByDay.value = day || []
    tokensByUser.value = user || []
    tokensByModel.value = model || []
    conversations.value = conv || []
  } catch (err) {
    error.value = messageOf(err)
  } finally {
    loading.value = false
  }
}

async function openMessages(conversation) {
  selectedConversation.value = conversation
  selectedMessages.value = []
  loadingMessages.value = true
  try {
    const list = await manageConversationMessages(conversation.id)
    selectedMessages.value = list || []
  } catch (err) {
    error.value = messageOf(err)
  } finally {
    loadingMessages.value = false
  }
}

onMounted(load)
</script>

<template>
  <section class="manage-panel">
    <div class="panel-head">
      <div>
        <h2>数据分析</h2>
        <p>汇总用户、语料、向量化进度、会话消息、token 用量，以及最近一次评测的 hit / recall / mrr。</p>
      </div>
      <button type="button" class="secondary-button" :disabled="loading" @click="load">刷新数据</button>
    </div>

    <p v-if="error" class="form-error">{{ error }}</p>
    <p v-if="loading" class="manage-loading"><span class="spinner"></span> 正在加载统计数据…</p>

    <template v-if="overview">
      <div class="stat-grid">
        <div class="stat-card"><span>用户 / 启用</span><strong>{{ num(overview.userCount) }} / {{ num(overview.enabledUserCount) }}</strong></div>
        <div class="stat-card"><span>语料 / ready</span><strong>{{ num(overview.corpusCount) }} / {{ num(overview.readyCorpusCount) }}</strong></div>
        <div class="stat-card"><span>切片 / 已索引</span><strong>{{ num(overview.chunkCount) }} / {{ num(overview.indexedChunkCount) }}</strong></div>
        <div class="stat-card"><span>会话 / 消息</span><strong>{{ num(overview.conversationCount) }} / {{ num(overview.messageCount) }}</strong></div>
        <div class="stat-card"><span>累计 token</span><strong>{{ num(overview.totalTokens) }}</strong></div>
        <div class="stat-card"><span>评测问题 / 运行</span><strong>{{ num(overview.evaluationQuestionCount) }} / {{ num(overview.evaluationRunCount) }}</strong></div>
      </div>

      <div class="panel-block">
        <h3>最近一次评测指标</h3>
        <p v-if="!latestEvaluation?.batchId" class="muted-text">还没有评测记录，请到「测试评测」页创建问题并运行。</p>
        <table v-else class="data-table">
          <thead><tr><th>k</th><th>hit@k</th><th>recall@k</th><th>mrr@k</th><th>题目数</th></tr></thead>
          <tbody>
            <tr v-for="item in latestEvaluation.aggregates" :key="item.k">
              <td>{{ item.k }}</td>
              <td>{{ item.hit.toFixed(4) }}</td>
              <td>{{ item.recall.toFixed(4) }}</td>
              <td>{{ item.mrr.toFixed(4) }}</td>
              <td>{{ item.questions }}</td>
            </tr>
          </tbody>
        </table>
        <p v-if="latestEvaluation?.batchId" class="muted-text">
          批次 {{ latestEvaluation.batchId }} · 完成时间 {{ time(latestEvaluation.finishedAt) }}
        </p>
      </div>

      <div class="panel-block">
        <h3>Token 用量（按天，最近 30 天有记录）</h3>
        <div class="table-scroll">
          <table class="data-table">
            <thead><tr><th>日期</th><th>消息数</th><th>prompt</th><th>completion</th><th>total</th></tr></thead>
            <tbody>
              <tr v-for="row in tokensByDay" :key="row.day">
                <td>{{ row.day }}</td><td>{{ num(row.messages) }}</td><td>{{ num(row.promptTokens) }}</td>
                <td>{{ num(row.completionTokens) }}</td><td>{{ num(row.totalTokens) }}</td>
              </tr>
              <tr v-if="!tokensByDay.length"><td colspan="5" class="empty-cell">暂无 token 记录</td></tr>
            </tbody>
          </table>
        </div>
      </div>

      <div class="two-column">
        <div class="panel-block">
          <h3>Token 用量（按用户）</h3>
          <div class="table-scroll">
            <table class="data-table">
              <thead><tr><th>用户</th><th>会话</th><th>消息</th><th>总 token</th></tr></thead>
              <tbody>
                <tr v-for="row in tokensByUser" :key="row.userId">
                  <td>{{ row.username }}</td><td>{{ num(row.conversations) }}</td>
                  <td>{{ num(row.messages) }}</td><td>{{ num(row.totalTokens) }}</td>
                </tr>
                <tr v-if="!tokensByUser.length"><td colspan="4" class="empty-cell">暂无用户</td></tr>
              </tbody>
            </table>
          </div>
        </div>
        <div class="panel-block">
          <h3>Token 用量（按模型）</h3>
          <div class="table-scroll">
            <table class="data-table">
              <thead><tr><th>模型</th><th>消息</th><th>总 token</th></tr></thead>
              <tbody>
                <tr v-for="row in tokensByModel" :key="row.model">
                  <td>{{ row.model }}</td><td>{{ num(row.messages) }}</td><td>{{ num(row.totalTokens) }}</td>
                </tr>
                <tr v-if="!tokensByModel.length"><td colspan="3" class="empty-cell">暂无模型记录</td></tr>
              </tbody>
            </table>
          </div>
        </div>
      </div>

      <div class="panel-block">
        <h3>全部用户会话</h3>
        <div class="table-scroll">
          <table class="data-table">
            <thead>
              <tr><th>ID</th><th>用户</th><th>人设</th><th>标题</th><th>消息</th><th>Token</th><th>更新时间</th><th></th></tr>
            </thead>
            <tbody>
              <tr v-for="row in conversations" :key="row.id">
                <td>{{ row.id }}</td>
                <td>{{ row.username }}（#{{ row.userId }}）</td>
                <td>{{ row.personaSender || '通用' }}<span v-if="row.personaMemberId" class="muted-text">（#{{ row.personaMemberId }}）</span></td>
                <td>{{ row.title || '未命名' }}</td>
                <td>{{ num(row.messageCount) }}</td>
                <td>{{ num(row.totalTokens) }}</td>
                <td>{{ time(row.updatedAt) }}</td>
                <td><button type="button" class="small-button" @click="openMessages(row)">查看消息</button></td>
              </tr>
              <tr v-if="!conversations.length"><td colspan="8" class="empty-cell">暂无会话</td></tr>
            </tbody>
          </table>
        </div>
      </div>

      <div v-if="selectedConversation" class="panel-block">
        <h3>会话 #{{ selectedConversation.id }} · {{ selectedConversation.title || '未命名' }}</h3>
        <p v-if="loadingMessages" class="manage-loading"><span class="spinner"></span> 正在加载消息…</p>
        <div v-else class="admin-message-list">
          <div v-for="msg in selectedMessages" :key="msg.id" class="admin-message" :class="msg.role">
            <div class="admin-message-head">
              <strong>{{ msg.role === 'user' ? '用户' : '助手' }}</strong>
              <span v-if="msg.model">{{ msg.model }}</span>
              <span>token: {{ msg.usage?.totalTokens ?? 0 }}</span>
              <span>{{ time(msg.createdAt) }}</span>
            </div>
            <div class="admin-message-body">{{ msg.content }}</div>
            <div v-if="msg.citations?.length" class="muted-text">引用 {{ msg.citations.length }} 条</div>
          </div>
          <p v-if="!selectedMessages.length" class="muted-text">该会话暂无消息</p>
        </div>
      </div>
    </template>
  </section>
</template>