<script setup>
import { computed } from 'vue'

const props = defineProps({
  trace: { type: Object, required: true },
})

const request = computed(() => props.trace?.request || {})
const retrieval = computed(() => props.trace?.retrieval || {})
const prompt = computed(() => props.trace?.prompt || {})
const generation = computed(() => props.trace?.generation || {})

const dense = computed(() => retrieval.value.denseCandidates || [])
const keyword = computed(() => retrieval.value.keywordCandidates || [])
const fused = computed(() => retrieval.value.fusedCandidates || [])
const reranked = computed(() => retrieval.value.rerankCandidates || [])
const finalCandidates = computed(() => retrieval.value.finalCandidates || [])
const contextCandidates = computed(() => retrieval.value.contextCandidates || [])

function fmtScore(value, digits = 4) {
  if (typeof value !== 'number' || Number.isNaN(value)) return '-'
  return value.toFixed(digits)
}

function fmtTokens(usage) {
  if (!usage) return '-'
  return `${generation.value.promptTokens ?? 0} / ${generation.value.completionTokens ?? 0} / ${generation.value.totalTokens ?? 0}`
}

function speakersText(speakers) {
  return (speakers || []).join('、') || '未知发言人'
}

function scopeText(scopes) {
  if (!scopes?.length) return '全库（不限制）'
  return scopes.map((s) => `${s.corpusId}:${s.speaker}`).join('，')
}
</script>

<template>
  <details class="debug-panel">
    <summary class="debug-panel-summary">
      <span class="debug-panel-title">Debug · 请求数据链路</span>
      <span class="debug-panel-stats">
        向量 {{ dense.length }} · 关键词 {{ keyword.length }} · 融合 {{ fused.length }} ·
        rerank {{ reranked.length }} · 入上下文 {{ contextCandidates.length }} ·
        检索 {{ retrieval.elapsedMs ?? 0 }} ms
      </span>
    </summary>

    <div class="debug-panel-body">
      <section class="debug-section">
        <h4>请求与参数</h4>
        <div class="debug-kv-grid">
          <div><span>问题</span><strong>{{ request.question }}</strong></div>
          <div><span>人设</span><strong>{{ request.personaSender || '通用会话' }}</strong></div>
          <div><span>检索范围</span><strong>{{ scopeText(request.speakerScopes) }}</strong></div>
          <div><span>历史消息</span><strong>{{ request.historyCount ?? 0 }} 条</strong></div>
          <div><span>candidateTopK</span><strong>{{ request.candidateTopK ?? '-' }}</strong></div>
          <div><span>similarityThreshold</span><strong>{{ request.similarityThreshold ?? '-' }}</strong></div>
          <div><span>keywordTopK</span><strong>{{ request.keywordTopK ?? '-' }}</strong></div>
          <div><span>rrfK</span><strong>{{ request.rrfK ?? '-' }}</strong></div>
          <div><span>rerankTopN</span><strong>{{ request.rerankTopN ?? '-' }}</strong></div>
          <div><span>rerankMinScore</span><strong>{{ request.rerankMinScore ?? '-' }}</strong></div>
          <div><span>contextMaxTokens</span><strong>{{ request.contextMaxTokens ?? '-' }}</strong></div>
          <div><span>contextMaxChunks</span><strong>{{ request.contextMaxChunks ?? '-' }}</strong></div>
        </div>
      </section>

      <section class="debug-section">
        <h4>1. Dense 向量召回（{{ dense.length }}）</h4>
        <p v-if="!dense.length" class="debug-empty">无候选</p>
        <div v-else class="debug-list">
          <div v-for="(item, idx) in dense" :key="`dense-${item.chunkId}-${idx}`" class="debug-item">
            <div class="debug-item-head">
              <span class="debug-rank">#{{ idx + 1 }}</span>
              <span>chunk {{ item.chunkId }} · corpus {{ item.corpusId }} · 切片 #{{ item.chunkIndex }}</span>
              <span class="debug-score">向量分 {{ fmtScore(item.score, 3) }}</span>
            </div>
            <div class="debug-speakers">{{ speakersText(item.speakers) }}</div>
            <p class="debug-text">{{ item.text }}</p>
          </div>
        </div>
      </section>

      <section class="debug-section">
        <h4>2. MySQL 关键词召回（{{ keyword.length }}）</h4>
        <p v-if="retrieval.keywordDegraded" class="debug-warning">
          关键词召回已降级：{{ retrieval.keywordError || '关键词检索失败' }}
        </p>
        <p v-if="!keyword.length" class="debug-empty">无候选</p>
        <div v-else class="debug-list">
          <div v-for="(item, idx) in keyword" :key="`kw-${item.chunkId}-${idx}`" class="debug-item">
            <div class="debug-item-head">
              <span class="debug-rank">#{{ idx + 1 }}</span>
              <span>chunk {{ item.chunkId }} · corpus {{ item.corpusId }} · 切片 #{{ item.chunkIndex }}</span>
              <span class="debug-score">kw_score {{ fmtScore(item.score, 3) }}</span>
            </div>
            <div class="debug-speakers">{{ speakersText(item.speakers) }}</div>
            <p class="debug-text">{{ item.text }}</p>
          </div>
        </div>
      </section>

      <section class="debug-section">
        <h4>3. RRF 融合（{{ fused.length }}）</h4>
        <p v-if="!fused.length" class="debug-empty">无候选</p>
        <div v-else class="debug-list">
          <div v-for="item in fused" :key="`fused-${item.chunkId}`" class="debug-item">
            <div class="debug-item-head">
              <span class="debug-rank">#{{ item.coarseRank }}</span>
              <span>chunk {{ item.chunkId }} · corpus {{ item.corpusId }} · 切片 #{{ item.chunkIndex }}</span>
              <span class="debug-score">fusion {{ fmtScore(item.fusionScore) }}</span>
            </div>
            <div class="debug-meta-line">
              dense #{{ item.denseRank || '-' }} · keyword #{{ item.keywordRank || '-' }} ·
              {{ speakersText(item.speakers) }}
            </div>
            <p class="debug-text">{{ item.text }}</p>
          </div>
        </div>
      </section>

      <section class="debug-section">
        <h4>4. Rerank 精排（返回 {{ reranked.length }}）</h4>
        <p v-if="!reranked.length" class="debug-empty">无 rerank 结果</p>
        <div v-else class="debug-list">
          <div v-for="item in reranked" :key="`rerank-${item.chunkId}-${item.rerankOrder}`" class="debug-item" :class="{ dropped: !item.kept }">
            <div class="debug-item-head">
              <span class="debug-rank">#{{ item.rerankOrder }}</span>
              <span>chunk {{ item.chunkId }} · 粗排 #{{ item.coarseRank }}</span>
              <span class="debug-score">rerank {{ fmtScore(item.rerankScore, 3) }}</span>
            </div>
            <div class="debug-meta-line">
              <span :class="item.kept ? 'debug-keep' : 'debug-drop'">
                {{ item.kept ? '保留' : `丢弃：${item.dropReason || '未通过过滤'}` }}
              </span>
              · {{ speakersText(item.speakers) }}
            </div>
            <p class="debug-text">{{ item.text }}</p>
          </div>
        </div>
      </section>

      <section class="debug-section">
        <h4>5. 最终候选进入上下文（{{ contextCandidates.length }}）</h4>
        <p v-if="retrieval.skipReason" class="debug-warning">{{ retrieval.skipReason }}</p>
        <p v-if="!contextCandidates.length" class="debug-empty">未生成上下文</p>
        <div v-else class="debug-list">
          <div v-for="item in contextCandidates" :key="`ctx-${item.citationIndex}`" class="debug-item">
            <div class="debug-item-head">
              <span class="debug-rank">[{{ item.citationIndex }}]</span>
              <span>chunk {{ item.chunkId }} · corpus {{ item.corpusId }} · 切片 #{{ item.chunkIndex }}</span>
              <span class="debug-score">向量 {{ fmtScore(item.vectorScore, 3) }} / rerank {{ fmtScore(item.rerankScore, 3) }}</span>
            </div>
            <div class="debug-speakers">{{ speakersText(item.speakers) }}</div>
            <p class="debug-text">{{ item.text }}</p>
          </div>
        </div>
        <p v-if="finalCandidates.length" class="debug-hint">
          通过 rerank 阈值的候选 {{ finalCandidates.length }} 条；最终按 token / 条数预算进入上下文的为 {{ contextCandidates.length }} 条。
        </p>
      </section>

      <section class="debug-section">
        <h4>6. Prompt 与上下文</h4>
        <div class="debug-kv-grid">
          <div><span>引用条数</span><strong>{{ prompt.citationCount ?? 0 }}</strong></div>
          <div><span>上下文 token</span><strong>{{ prompt.contextTokens ?? 0 }}</strong></div>
        </div>
        <div class="debug-block">
          <div class="debug-block-label">System Prompt</div>
          <pre class="debug-pre">{{ prompt.systemPrompt || '（空）' }}</pre>
        </div>
        <div class="debug-block">
          <div class="debug-block-label">参考资料上下文</div>
          <pre class="debug-pre">{{ prompt.contextText || '（空）' }}</pre>
        </div>
        <div class="debug-block">
          <div class="debug-block-label">User Prompt</div>
          <pre class="debug-pre">{{ prompt.userPrompt || '（空）' }}</pre>
        </div>
      </section>

      <section class="debug-section">
        <h4>7. 生成结果</h4>
        <div class="debug-kv-grid">
          <div><span>模型</span><strong>{{ generation.model || '-' }}</strong></div>
          <div><span>是否回答</span><strong>{{ generation.answered ? '是' : '否（兜底）' }}</strong></div>
          <div><span>Tokens（prompt / completion / total）</span><strong>{{ fmtTokens(generation) }}</strong></div>
          <div><span>总耗时</span><strong>{{ generation.latencyMs ?? 0 }} ms</strong></div>
        </div>
      </section>
    </div>
  </details>
</template>
