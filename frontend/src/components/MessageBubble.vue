<script setup>
import { computed, ref, watch } from 'vue'
import DebugTracePanel from './DebugTracePanel.vue'

const props = defineProps({
  message: { type: Object, required: true },
  showCitations: { type: Boolean, default: false },
  showDebug: { type: Boolean, default: false },
})

const activeCitation = ref(null)

watch(
  () => props.message.id,
  () => {
    activeCitation.value = null
  },
)

const citationMap = computed(() => {
  const map = new Map()
  for (const citation of props.message.citations || []) {
    map.set(citation.index, citation)
  }
  return map
})

const segments = computed(() => {
  const content = props.message.content || ''
  if (props.message.role !== 'assistant' || !props.showCitations) {
    return [{ type: 'text', text: content }]
  }
  const parts = content.split(/(\[\d+\])/g)
  return parts
    .filter((part) => part.length > 0)
    .map((part) => {
      const match = /^\[(\d+)\]$/.exec(part)
      if (match) {
        return { type: 'cite', text: part, index: Number(match[1]) }
      }
      return { type: 'text', text: part }
    })
})

const selectedCitation = computed(() => {
  if (activeCitation.value == null) return null
  return citationMap.value.get(activeCitation.value) || null
})

function toggleCitation(index) {
  activeCitation.value = activeCitation.value === index ? null : index
}

function formatDateTime(value) {
  if (!value) return ''
  return String(value).replace('T', ' ').slice(0, 16)
}

function formatScore(value) {
  if (typeof value !== 'number') return '-'
  return value.toFixed(3)
}
</script>

<template>
  <div class="message-row" :class="message.role">
    <div v-if="message.role === 'assistant'" class="avatar assistant-avatar">Q</div>
    <div class="message-content">
      <div v-if="message.role === 'assistant'" class="message-author">
        {{ message.personaLabel || 'ChatQy 助手' }}
      </div>

      <div class="bubble" :class="{ streaming: message.streaming }">
        <template v-if="message.streaming && !message.content">
          <span class="typing-dots"><i></i><i></i><i></i></span>
        </template>
        <template v-else>
          <template v-for="(segment, index) in segments" :key="index">
            <button
              v-if="segment.type === 'cite' && message.role === 'assistant' && citationMap.has(segment.index)"
              type="button"
              class="cite-inline"
              :class="{ active: activeCitation === segment.index }"
              :title="`查看引用 [${segment.index}]`"
              @click="toggleCitation(segment.index)"
            >
              {{ segment.text }}
            </button>
            <span v-else>{{ segment.text }}</span>
          </template>
          <span v-if="message.streaming" class="stream-cursor"></span>
        </template>
      </div>

      <div v-if="message.role === 'assistant' && !message.streaming" class="message-meta">
        <span v-if="message.model && message.model !== 'none'">{{ message.model }}</span>
        <span v-if="message.usage?.totalTokens">tokens {{ message.usage.totalTokens }}</span>
        <span v-if="message.latencyMs != null">{{ message.latencyMs }} ms</span>
        <span v-if="message.answered === false" class="no-answer-tag">未命中知识库</span>
      </div>

      <div v-if="message.role === 'assistant' && showCitations && selectedCitation" class="citation-detail">
        <div class="citation-detail-head">
          <span class="citation-index">[{{ selectedCitation.index }}]</span>
          <span class="citation-sources">
            {{ (selectedCitation.speakers || []).join('、') || '未知发言人' }}
          </span>
          <span class="citation-range">
            {{ formatDateTime(selectedCitation.startTime) }} ~ {{ formatDateTime(selectedCitation.endTime) }}
          </span>
          <button type="button" class="citation-close" @click="activeCitation = null">×</button>
        </div>
        <p class="citation-text">{{ selectedCitation.text }}</p>
        <div class="citation-scores">
          <span>向量分 {{ formatScore(selectedCitation.vectorScore) }}</span>
          <span>rerank 分 {{ formatScore(selectedCitation.rerankScore) }}</span>
          <span>切片 #{{ selectedCitation.chunkId }}</span>
        </div>
      </div>

      <div v-if="message.role === 'assistant' && showCitations && message.citations?.length" class="citation-bar">
        <button
          v-for="citation in message.citations"
          :key="citation.index"
          type="button"
          class="citation-chip"
          :class="{ active: activeCitation === citation.index }"
          @click="toggleCitation(citation.index)"
        >
          [{{ citation.index }}] {{ (citation.speakers || []).join('、') || '引用' }}
        </button>
      </div>

      <DebugTracePanel
        v-if="message.role === 'assistant' && showDebug && message.debugTrace"
        :trace="message.debugTrace"
      />
    </div>
  </div>
</template>