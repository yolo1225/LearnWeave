<script setup lang="ts">
import InputGroup from '../components/ui/InputGroup.vue'
import Input from '../components/ui/Input.vue'
import { nextTick, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { citation, searchCollection } from '../api/content'
import type { SearchResponse, SearchResult } from '../api/types'
import { AlertCircle, ArrowUpRight, LoaderCircle, Search as SearchIcon } from 'lucide-vue-next'

const route = useRoute()
const collectionId = String(route.params.collectionId)
const query = ref(typeof route.query.q === 'string' ? route.query.q : '')
const response = ref<SearchResponse | null>(null)
const selected = ref<SearchResult | null>(null)
const citationText = ref('')
const loading = ref(false)
const citationLoading = ref(false)
const error = ref('')

let citationRequest = 0
const citationError = ref('')
const preview = ref<HTMLElement>()

async function submit() {
  if (!query.value.trim() || loading.value) return
  loading.value = true
  error.value = ''
  citationRequest++
  response.value = null
  selected.value = null
  citationText.value = ''
  try { response.value = await searchCollection(collectionId, query.value.trim()) }
  catch (cause) { error.value = cause instanceof Error ? cause.message : '搜索暂时不可用。' }
  finally { loading.value = false }
}

async function openCitation(result: SearchResult) {
  const request = ++citationRequest
  citationError.value = ''
  selected.value = result
  void nextTick(() => {
    if (request === citationRequest && window.matchMedia?.('(max-width: 767px)').matches) preview.value?.focus()
  })
  citationLoading.value = true
  citationText.value = ''
  try {
    const resultValue = await citation(result)
    if (request !== citationRequest) return
    citationText.value = typeof resultValue.text === 'string' ? resultValue.text : typeof resultValue.context === 'string' ? resultValue.context : ''
    if (!citationText.value.trim()) citationError.value = '没有可展示的引用正文，请打开来源核对。'
  } catch (cause) { if (request === citationRequest) citationError.value = cause instanceof Error ? cause.message : '引用当前无法读取。' }
  finally { if (request === citationRequest) citationLoading.value = false }
}

onMounted(() => { if (query.value) void submit() })
</script>

<template>
  <section class="page-content search-page">
    <div class="breadcrumb-row"><RouterLink to="/library">资料库</RouterLink><span>/</span><RouterLink :to="`/collections/${collectionId}`">返回集合</RouterLink><span>/</span><span>搜索</span></div>
    <div class="page-heading"><div><h1>搜索学习资料</h1><p>仅检索当前集合已就绪的索引；未索引来源会单独计数。</p></div></div>
    <form class="search-form" @submit.prevent="submit"><InputGroup><template #leading><SearchIcon :size="18" /></template><Input v-model="query" class="search-input" maxlength="1000" placeholder="输入概念、问题或 SQL 片段" aria-label="搜索资料" required /></InputGroup><button class="primary-button" :disabled="loading || !query.trim()"><LoaderCircle v-if="loading" class="spin" :size="15" /><SearchIcon v-else :size="15" />搜索</button></form>
    <div v-if="error" class="notice notice-error page-notice" role="alert"><AlertCircle :size="16" />{{ error }}<button class="text-button" @click="submit">重试</button></div>
    <div v-if="response" class="search-summary"><span>{{ response.results.length }} 条检索结果</span><span v-if="response.notIndexedCount">{{ response.notIndexedCount }} 个来源尚未建立可用索引</span></div>
    <div v-if="loading" class="loading-panel"><LoaderCircle class="spin" :size="20" />正在搜索已授权资料</div>
    <div v-else-if="response && response.results.length === 0" class="empty-panel"><div class="empty-symbol"><SearchIcon :size="21" /></div><h2>没有找到匹配内容</h2><p>可以换一个关键词；如果来源尚未索引，搜索范围会在来源状态中显示。</p></div>
    <div v-else-if="response" class="search-layout"><div class="result-list"><button v-for="(item, index) in response.results" :key="`${item.buildId}:${item.chunkId}`" class="result-card" :aria-pressed="selected === item" :class="{ selected: selected === item }" @click="openCitation(item)"><span class="result-number">{{ String(index + 1).padStart(2, '0') }}</span><span class="result-copy"><strong>{{ item.title }}</strong><span>{{ item.snippet || item.text }}</span><small>{{ item.isCurrent === false ? '历史修订' : '当前来源' }}<template v-if="item.distance !== undefined"> · 距离 {{ item.distance.toFixed(3) }}</template></small></span><ArrowUpRight :size="15" /></button></div><aside v-if="selected" ref="preview" tabindex="-1" class="citation-panel"><p class="eyebrow">引用预览</p><div class="citation-head"><h2>{{ selected.title }}</h2><RouterLink class="icon-control" :to="`/sources/${selected.sourceId}`" aria-label="打开来源详情"><ArrowUpRight :size="16" /></RouterLink></div><div v-if="citationLoading" class="loading-panel"><LoaderCircle class="spin" :size="18" />正在重新核验引用权限</div><div v-else-if="citationError" role="alert" class="notice notice-error">{{ citationError }}<button class="text-button" @click="openCitation(selected)">重试引用</button></div><pre v-else class="citation-text">{{ citationText }}</pre><RouterLink class="secondary-button citation-open" :to="`/sources/${selected.sourceId}`">打开来源 <ArrowUpRight :size="14" /></RouterLink></aside><aside v-else class="citation-placeholder"><SearchIcon /><h2>核对引用</h2><p>选择一条结果，核验权限后在这里查看原文。</p></aside></div>
  </section>
</template>
