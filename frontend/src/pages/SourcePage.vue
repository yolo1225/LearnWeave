<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ApiError } from '../api/client'
import { deleteSource, deletionPreview, deletionStatus, getJob, getSource, getSourceText, readOriginal, retryDeletion, retryIndex, retryJob } from '../api/content'
import type { SourceDetail } from '../api/types'
import { AlertCircle, ArrowDownToLine, ArrowLeft, BookOpen, FileText, LoaderCircle, RefreshCw, RotateCcw, Trash2 } from 'lucide-vue-next'
import PdfReviewPanel from '../components/PdfReviewPanel.vue'
import PdfOriginalPreview from '../components/PdfOriginalPreview.vue'

const pdfPage = ref(1)
const enlarged = ref(false)
const route = useRoute()
const router = useRouter()
const sourceId = computed(() => String(route.params.sourceId))
const detail = ref<SourceDetail | null>(null)
const content = ref<{ parsingRevisionId: string; text: string; blocks: Array<Record<string, unknown>> } | null>(null)
const loading = ref(true)
const error = ref('')
const retrying = ref(false)
const deleting = ref(false)
const deletionPreviewValue = ref<{ impactVersion: string; collectionIds: string[]; processingJobs: number; parsingRevisions: number; sharedOriginal: boolean; unavailableScopes: string[] } | null>(null)
const deletionState = ref<{ deletionId: string; state: string; stage: string; failureCode: string | null } | null>(null)
let timer: number | undefined

async function refresh() {
  loading.value = true
  error.value = ''
  try {
    const value = await getSource(sourceId.value)
    if (detail.value?.sourceVersionId !== value.sourceVersionId) pdfPage.value = 1
    detail.value = value
    if (value.source.readable) {
      const text = await getSourceText(sourceId.value, value.sourceVersionId)
      content.value = text
    } else content.value = null
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '来源暂时无法读取。'
    if (cause instanceof ApiError && cause.status === 401) await router.replace('/login')
  } finally { loading.value = false }
}

async function retryProcessing() {
  if (!detail.value?.processing?.jobId) return
  retrying.value = true
  try {
    await retryJob(sourceId.value, detail.value.sourceVersionId, detail.value.processing.jobId)
    await refresh()
  } catch (cause) { error.value = cause instanceof Error ? cause.message : '处理重试未能受理。' }
  finally { retrying.value = false }
}

async function retryIndexBuild() {
  const current = detail.value
  if (!current?.indexBuild?.buildId) return
  retrying.value = true
  try { await retryIndex(sourceId.value, current.sourceVersionId, current.indexBuild.buildId); await refresh() }
  catch (cause) { error.value = cause instanceof Error ? cause.message : '索引重试未能受理。' }
  finally { retrying.value = false }
}

async function downloadOriginal() {
  if (!detail.value) return
  try {
    const blob = await readOriginal(sourceId.value, detail.value.sourceVersionId)
    const url = URL.createObjectURL(blob)
    const anchor = document.createElement('a')
    anchor.href = url
    anchor.download = detail.value.source.title
    anchor.click()
    URL.revokeObjectURL(url)
  } catch (cause) { error.value = cause instanceof Error ? cause.message : '原件读取失败。' }
}

async function previewDelete() {
  try { deletionPreviewValue.value = await deletionPreview(sourceId.value) }
  catch (cause) { error.value = cause instanceof Error ? cause.message : '无法读取删除影响。' }
}

async function confirmDelete() {
  if (!deletionPreviewValue.value || deleting.value) return
  deleting.value = true
  try {
    const status = await deleteSource(sourceId.value, deletionPreviewValue.value.impactVersion)
    deletionState.value = { deletionId: status.deletionId, state: status.state, stage: status.stage, failureCode: status.failureCode }
    deletionPreviewValue.value = null
    await refresh()
  } catch (cause) { error.value = cause instanceof Error ? cause.message : '删除请求未能受理。' }
  finally { deleting.value = false }
}

async function poll() {
  const current = detail.value
  if (current?.processing?.jobId && !current.source.readable) {
    try {
      const status = await getJob(sourceId.value, current.sourceVersionId, current.processing.jobId)
      if (status.state !== current.processing.state || status.resultId !== current.processing.resultId) await refresh()
    } catch { /* state will be refreshed when user requests it */ }
  }
  if (deletionState.value) {
    try {
      const status = await deletionStatus(sourceId.value, deletionState.value.deletionId)
      deletionState.value = status
      if (status.state === 'succeeded') await router.replace('/library')
    } catch { /* preserve last confirmed deletion state */ }
  }
}

async function retryRemoval() {
  if (!deletionState.value) return
  try { deletionState.value = await retryDeletion(sourceId.value, deletionState.value.deletionId) }
  catch (cause) { error.value = cause instanceof Error ? cause.message : '清理重试未能受理。' }
}

const formatBytes = (bytes: number) => bytes < 1024 * 1024 ? `${Math.ceil(bytes / 1024)} KB` : `${(bytes / 1024 / 1024).toFixed(1)} MB`
const isPdf = computed(() => detail.value?.source.format?.toLowerCase() === 'pdf')

watch(sourceId, () => { content.value = null; detail.value = null; void refresh() })
onMounted(() => { void refresh(); timer = window.setInterval(() => { void poll() }, 5000) })
onUnmounted(() => { if (timer) window.clearInterval(timer) })
</script>

<template>
  <section class="page-content source-page">
    <div class="breadcrumb-row"><RouterLink to="/library">资料库</RouterLink><span>/</span><span>来源详情</span></div>
    <div v-if="loading && !detail" class="loading-panel"><LoaderCircle class="spin" :size="20" />正在读取来源</div>
    <div v-else-if="error && !detail" class="notice notice-error page-notice"><AlertCircle :size="16" />{{ error }}<button class="text-button" @click="refresh">重试</button></div>
    <template v-else-if="detail">
      <div class="source-detail-heading"><RouterLink class="back-button icon-control" to="/library" aria-label="返回资料库"><ArrowLeft :size="18" /></RouterLink><div class="source-detail-title"><div class="source-detail-icon"><FileText :size="18" /></div><div><p class="source-meta">{{ detail.source.format?.toUpperCase() }} · {{ formatBytes(detail.source.byteSize) }}</p><h1>{{ detail.source.title }}</h1><p>来源版本 {{ detail.sourceVersionId }}</p></div></div><div class="heading-actions"><button class="secondary-button" :disabled="detail.source.originalAvailable === false" @click="downloadOriginal"><ArrowDownToLine :size="15" />下载原件</button><button class="icon-control danger-control" aria-label="删除来源" title="删除来源" @click="previewDelete"><Trash2 :size="16" /></button><button class="icon-control" aria-label="刷新来源" title="刷新" @click="refresh"><RefreshCw :size="16" /></button></div></div>
      <div v-if="error" class="notice notice-error page-notice" role="alert"><AlertCircle :size="16" />{{ error }}</div>
      <div v-if="deletionState" class="notice" :class="deletionState.state === 'failed' ? 'notice-error' : ''"><LoaderCircle v-if="deletionState.state !== 'succeeded'" class="spin" :size="15" /><span>来源删除：{{ deletionState.state }} · {{ deletionState.stage }}<template v-if="deletionState.failureCode"> · {{ deletionState.failureCode }}</template></span><button v-if="deletionState.state === 'failed'" class="text-button" @click="retryRemoval">重试清理</button></div>
      <section v-if="deletionPreviewValue" class="confirm-panel"><div><h2>确认删除来源</h2><p>删除会撤销该来源的读取与索引访问，并启动清理。该操作会影响 {{ deletionPreviewValue.collectionIds.length }} 个集合关联、{{ deletionPreviewValue.processingJobs }} 个处理任务和 {{ deletionPreviewValue.parsingRevisions }} 个解析修订。</p><p v-if="deletionPreviewValue.unavailableScopes.length" class="field-error">部分关联范围当前不可用，详见：{{ deletionPreviewValue.unavailableScopes.join('、') }}</p></div><div class="confirm-actions"><button class="secondary-button" @click="deletionPreviewValue = null">取消</button><button class="danger-button" :disabled="deleting" @click="confirmDelete">{{ deleting ? '正在提交…' : '确认删除来源' }}</button></div></section>
      <div class="source-status-grid"><article class="status-card"><span>来源处理</span><strong :class="detail.source.readable ? 'text-success' : 'text-warning'">{{ detail.source.readable ? '可读' : detail.processing?.state || '处理中' }}</strong><small v-if="detail.processing">{{ detail.processing.failureCode || (detail.processing.updatedAt ? `更新于 ${new Date(detail.processing.updatedAt).toLocaleString()}` : `任务 ${detail.processing.jobId}`) }}</small><button v-if="detail.processing?.retryable" class="text-button status-action" :disabled="retrying" @click="retryProcessing"><RotateCcw :size="13" />重试处理</button></article><article class="status-card"><span>索引状态</span><strong :class="detail.source.searchable ? 'text-success' : 'text-muted'">{{ detail.source.searchable ? '可搜索' : detail.indexBuild?.state || detail.indexing || '尚未建立' }}</strong><small v-if="detail.indexBuild">{{ detail.indexBuild.chunkCount ?? 0 }} 个片段<template v-if="detail.indexBuild.failureCode"> · {{ detail.indexBuild.failureCode }}</template></small><button v-if="detail.indexBuild?.state === 'failed' && detail.indexBuild.retryable" class="text-button status-action" :disabled="retrying" @click="retryIndexBuild"><RotateCcw :size="13" />重试索引</button></article><article class="status-card"><span>原件状态</span><strong :class="detail.source.originalAvailable === false ? 'text-warning' : 'text-muted'">{{ detail.source.originalAvailable === null ? '未知' : detail.source.originalAvailable ? '可用' : '不可用' }}</strong><small>{{ detail.source.storageCheckedAt ? `核对于 ${new Date(detail.source.storageCheckedAt).toLocaleString()}` : '服务端尚未核验' }}</small></article></div>
      <section v-if="isPdf && detail.processing?.jobId && !detail.source.readable" class="feature-action-panel"><div class="feature-action-icon"><FileText :size="18" /></div><div><h2>PDF 校对</h2><p>处理候选可用后，逐页确认或跳过，再发布解析修订。</p></div><RouterLink class="secondary-button" :to="`/sources/${sourceId}/review`">打开校对</RouterLink></section>
      <PdfOriginalPreview v-if="isPdf && detail.source.originalAvailable !== false" v-model:page="pdfPage" :source-id="sourceId" :version-id="detail.sourceVersionId" :title="detail.source.title" />
      <PdfReviewPanel v-if="isPdf && route.query.review === '1' && detail.processing?.jobId" :source-id="sourceId" :version-id="detail.sourceVersionId" :job-id="detail.processing.jobId" @published="refresh" />
      <section class="reader-panel"><div class="reader-heading"><div><span class="reader-title-icon"><BookOpen :size="16" /></span><h2>解析正文</h2><button v-if="detail.source.readable" class="text-button" :aria-pressed="enlarged" @click="enlarged = !enlarged">{{ enlarged ? '标准字号' : '大号阅读' }}</button></div><span v-if="detail.activeParsingRevisionId" class="revision-id">修订 {{ detail.activeParsingRevisionId }}</span></div><div v-if="!detail.source.readable" class="reader-empty"><LoaderCircle v-if="detail.processing && !detail.processing.failureCode" class="spin" :size="18" /><AlertCircle v-else :size="18" /><span>{{ detail.processing?.failureCode ? `解析失败：${detail.processing.failureCode}` : '正文尚未可读，服务处理完成后会显示在这里。' }}</span></div><div v-else-if="content" class="source-text" tabindex="0" :class="{ enlarged }">{{ content.text }}</div><div v-else class="loading-panel"><LoaderCircle class="spin" :size="18" />正在读取解析正文</div></section>
    </template>
  </section>
</template>

