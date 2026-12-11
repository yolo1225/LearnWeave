<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { getSourceCitation, searchCollection, type SourceCitation } from '../api/sources'
import { friendlyError } from '../stores/uploadQueue'
import { ApiError } from '../api/client'
function searchError(cause: unknown) {
  if (cause instanceof ApiError) {
    if (cause.status === 404 || cause.status === 410) return '资料已移除、不可访问或历史引用已清理，请刷新集合。'
    if (cause.status === 409) return '集合内容或索引已变化，请重新搜索。'
    if (cause.status === 422) return '查询内容过长或参数无效，请缩短后再试。'
    if (cause.status === 429) return '搜索处理额度暂时不足，请稍后重试。'
    if (cause.status === 503) return '搜索服务暂不可用，请查看资料处理状态；原文仍可阅读。'
  }
  return friendlyError(cause)
}

const props = defineProps<{ collectionId: string }>()
const query = ref('')
const loading = ref(false)
const error = ref('')
const message = ref('')
const results = ref<SourceCitation[]>([])
const citation = ref<SourceCitation | null>(null)
const opening = ref(false)
let generation = 0
let openGeneration = 0
const highlighted = computed(() => {
  if (!citation.value) return { before: '', match: '', after: '' }
  const c = citation.value
  const points = Array.from(c.text)
  const start = c.exactMatchLocator.startCodePoint - c.contextLocator.startCodePoint
  const end = c.exactMatchLocator.endCodePoint - c.contextLocator.startCodePoint
  return { before: points.slice(0, start).join(''), match: points.slice(start, end).join(''), after: points.slice(end).join('') }
})
function reset() {
  generation++; openGeneration++; results.value = []; citation.value = null
  message.value = ''; error.value = ''; loading.value = false; opening.value = false
}
watch(() => props.collectionId, reset)
onUnmounted(reset)
async function submitSearch() {
  if (loading.value) return
  const text = query.value.trim()
  if (!text || Array.from(text).length > 1000) { error.value = '请输入 1 至 1000 个字符。'; return }
  const current = ++generation
  openGeneration++; citation.value = null; results.value = []; error.value = ''; message.value = ''; loading.value = true
  try {
    const response = await searchCollection(props.collectionId, text)
    if (current !== generation) return
    results.value = response.results
    message.value = `${response.results.length} 条匹配结果。${response.notIndexedCount ? '部分资料暂时无法搜索，可在资料详情查看处理状态。' : ''}`
  } catch (cause) { if (current === generation) error.value = searchError(cause) }
  finally { if (current === generation) loading.value = false }
}
async function open(hit: SourceCitation) {
  const current = ++openGeneration
  citation.value = null; opening.value = true; error.value = ''
  try {
    // 点击时重新读取并授权，不直接把旧搜索结果当作仍有效的原文。
    const result = await getSourceCitation(hit)
    if (current === openGeneration) citation.value = result
  } catch (cause) {
    if (current === openGeneration) {
      error.value = searchError(cause)
      if (cause instanceof ApiError && (cause.status === 404 || cause.status === 410)) {
        results.value = results.value.filter(result => result.buildId !== hit.buildId || result.chunkId !== hit.chunkId)
        message.value = '失效引用已从本次结果中移除，请重新搜索。'
      }
    }
  }
  finally { if (current === openGeneration) opening.value = false }
}
</script>

<template>
  <section class="collection-search" aria-labelledby="collection-search-heading">
    <h2 id="collection-search-heading">搜索这份集合</h2>
    <p id="search-help">资料解析后自动准备搜索。提交查询时，查询文本会交由已配置的阿里云向量服务处理。</p>
    <div role="search">
      <form aria-labelledby="collection-search-heading" @submit.prevent="submitSearch">
        <label for="collection-query">搜索问题或关键词</label>
        <div class="search-controls">
          <input id="collection-query" v-model="query" name="query" type="search" required maxlength="2000" enterkeyhint="search" aria-describedby="search-help" autocapitalize="none" :spellcheck="false" />
          <button type="submit" :disabled="loading">{{ loading ? '搜索中…' : '搜索资料' }}</button>
        </div>
      </form>
    </div>
    <p v-if="error" role="alert" class="search-error">{{ error }}</p>
    <p role="status">{{ message }}</p>
    <ol v-if="results.length" class="search-results">
      <li v-for="hit in results" :key="hit.buildId + hit.chunkId">
        <button type="button" @click="open(hit)">{{ hit.title }} · 查看原文</button>
        <p>{{ hit.snippet }}</p>
      </li>
    </ol>
    <p v-if="opening" role="status">正在核对引用并读取原文…</p>
    <section v-if="citation" class="citation" aria-label="引用原文">
      <header><h3>{{ citation.title }}</h3><button type="button" @click="citation = null">关闭原文</button></header>
      <p v-if="!citation.isCurrent">这是历史解析中的引用。</p>
      <p v-if="citation.physicalPages?.length">PDF 原页：第 {{ citation.physicalPages.join('、') }} 页</p>
      <p v-if="citation.contextTruncated">该片段因长度限制拆分，可能需要继续阅读原资料。</p>
      <pre>{{ highlighted.before }}<mark>{{ highlighted.match }}</mark>{{ highlighted.after }}</pre>
    </section>
  </section>
</template>

<style scoped>
.collection-search { padding: 1.25rem; margin-block: 1.5rem; border: 1px solid #dce5dc; border-radius: 12px; background: #fff; color: #284833; }
h2 { font-size: 1.1rem; margin: 0 0 .5rem; }
p { line-height: 1.6; overflow-wrap: anywhere; }
label { display: block; margin-block: .8rem .35rem; }
.search-controls { display: flex; gap: .7rem; flex-wrap: wrap; }
input { flex: 1; min-width: 12rem; min-height: 48px; border: 1px solid #67796c; border-radius: 6px; padding: .65rem; font: inherit; font-size: 1rem; }
button { min-height: 44px; border: 1px solid #58725f; border-radius: 6px; padding: .5rem .85rem; background: #f3f7f2; color: #284833; cursor: pointer; font: inherit; }
button:disabled { cursor: wait; opacity: .65; }
:focus-visible { outline: 3px solid #236b45; outline-offset: 3px; }
.search-error { color: #9b2929; }
.search-results { padding-inline-start: 1.5rem; }
.search-results li { margin-block: 1rem; }
.search-results p { white-space: pre-wrap; max-height: 12rem; overflow: auto; }
.citation { border-block-start: 1px solid #dce5dc; padding-block-start: 1rem; }
.citation header { display: flex; justify-content: space-between; gap: 1rem; }
pre { white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.8; max-height: 30rem; overflow: auto; }
mark { background: #f6df80; color: #292710; }
</style>
