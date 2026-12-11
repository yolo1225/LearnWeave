<script setup lang="ts">
import { computed, defineAsyncComponent, onUnmounted, ref, watch } from 'vue'
import CollectionSearch from './CollectionSearch.vue'
const PdfSourcePreview = defineAsyncComponent(() => import('./PdfSourcePreview.vue'))
const PdfReviewWorkspace = defineAsyncComponent(() => import('./PdfReviewWorkspace.vue'))
const PdfPublishedContent = defineAsyncComponent(() => import('./PdfPublishedContent.vue'))
import { addUploads, friendlyError, uploadQueue } from '../stores/uploadQueue'
import {
  confirmSourceDeletion,
  deleteCollection,
  downloadSourceOriginal,
  getCollectionDetail,
  getSourceDetail,
  getSourceCapabilities,
  getSourceDeletionStatus,
  getSourceText,
  listCollectionSources,
  previewSourceDeletion,
  renameCollection,
  removeSourceFromCollection,
  retrySourceDeletion,
  retrySourceIndex,
  type CollectionSource,
  type CollectionDetail,
  type SourceDeletionImpact,
  type SourceDeletionStatus,
  type SourceDetail,
  type SourceSummary,
  type SourceCapabilities,
  type SourceText,
} from '../api/sources'

const props = defineProps<{ collection: { collectionId: string; name: string } }>()
const emit = defineEmits<{
  back: []
  collectionDeleted: [collectionId: string]
  collectionUpdated: [collection: { collectionId: string; name: string }]
  navigate: [page: string]
  notify: [message: string]
}>()

const collectionDetail = ref<CollectionDetail | null>(null)
const collectionDetailLoading = ref(false)
const collectionDetailError = ref('')
const renameDialog = ref<HTMLDialogElement | null>(null)
const renameName = ref('')
const renameError = ref('')
const renamePending = ref(false)
const deleteCollectionDialog = ref<HTMLDialogElement | null>(null)
const deleteCollectionError = ref('')
const deleteCollectionPending = ref(false)

const sources = ref<CollectionSource[]>([])
const nextCursor = ref<string | null>(null)
const loading = ref(false)
const loadingMore = ref(false)
const sourcesError = ref('')
const sourceCapabilities = ref<SourceCapabilities | null>(null)

const importDialog = ref<HTMLDialogElement | null>(null)
const fileInput = ref<HTMLInputElement | null>(null)
const selectedFiles = ref<File[]>([])
const externalProcessingConsent = ref(false)
const importError = ref('')
const dragging = ref(false)

const removeDialog = ref<HTMLDialogElement | null>(null)
const removeTarget = ref<CollectionSource | null>(null)
const removingLinkId = ref('')
const removeError = ref('')

const deletionDialog = ref<HTMLDialogElement | null>(null)
const deletionTarget = ref<SourceSummary | null>(null)
const deletionImpact = ref<SourceDeletionImpact | null>(null)
const deletionPreviewLoading = ref(false)
const deletionPending = ref(false)
const deletionError = ref('')
const deletionOperation = ref<{ sourceId: string; status: SourceDeletionStatus } | null>(null)
const deletionStatusError = ref('')
const deletionStatusLoading = ref(false)
let deletionPollTimer: ReturnType<typeof setTimeout> | undefined
let deletionPollAttempts = 0

const sourceDetailDialog = ref<HTMLDialogElement | null>(null)
const sourceDetailTarget = ref<SourceSummary | null>(null)
const sourceDetail = ref<SourceDetail | null>(null)
const sourceText = ref<SourceText | null>(null)
const sourceDetailLoading = ref(false)
const sourceTextLoading = ref(false)
const sourceDetailError = ref('')
const sourceTextError = ref('')
const originalDownloadId = ref('')
let indexPoll: ReturnType<typeof setTimeout> | undefined
let detailGeneration = 0
function scheduleIndexPoll(sourceId: string, generation: number, attempts = 0) {
  if (indexPoll) clearTimeout(indexPoll)
  if (attempts >= 120) return
  indexPoll = setTimeout(async () => {
    if (!sourceDetailDialog.value?.open || generation !== detailGeneration) return
    try {
      const detail = await getSourceDetail(sourceId)
      if (generation !== detailGeneration || !sourceDetailDialog.value?.open) return
      sourceDetail.value = detail
      if (['queued', 'building', 'blocked'].includes(detail.indexing ?? '')) scheduleIndexPoll(sourceId, generation, attempts + 1)
    } catch (error) { if (generation === detailGeneration) sourceDetailError.value = errorMessage(error) }
  }, 5000)
}
onUnmounted(() => { detailGeneration++; if (indexPoll) clearTimeout(indexPoll) })
const indexRetryPending = ref(false)
const indexRetryKey = ref('')
const indexLabels: Record<string, string> = { queued: '正在准备搜索', building: '正在处理搜索内容', ready: '可搜索', blocked: '暂时无法搜索', failed: '搜索处理失败', not_requested: '等待正文解析', revoked: '来源已失效' }
async function retryIndex() {
  const detail = sourceDetail.value
  if (!detail?.indexBuild?.buildId || indexRetryPending.value) return
  indexRetryPending.value = true
  indexRetryKey.value ||= crypto.randomUUID()
  try {
    const status = await retrySourceIndex(detail.source.sourceId, detail.sourceVersionId, detail.indexBuild.buildId, indexRetryKey.value)
    detail.indexBuild = status; detail.indexing = status.state; indexRetryKey.value = ''; scheduleIndexPoll(detail.source.sourceId, detailGeneration)
  } catch (error) { sourceDetailError.value = errorMessage(error) }
  finally { indexRetryPending.value = false }
}

const unavailableScopeLabels: Record<string, string> = {
  indexes: '检索索引',
  routes: '学习路线',
  notes: '个人笔记',
  generatedResources: '生成的学习资源',
  exports: '导出副本',
  backupReplay: '备份清理记录',
}
const unavailableScopeNames = computed(() => (deletionImpact.value?.unavailableScopes ?? [])
  .map((scope) => unavailableScopeLabels[scope] ?? scope))

const errorMessage = friendlyError
const hasPdfSelected = computed(() => selectedFiles.value.some(file => /\.pdf$/i.test(file.name)))
watch(() => uploadQueue.revision, () => {
  void loadSources()
  void loadCollectionDetail()
})

const displayCollectionName = computed(() => collectionDetail.value?.name ?? props.collection.name)
const uploadLimitDescription = computed(() => {
  const value = sourceCapabilities.value
  if (!value) return '正在读取当前允许的格式和大小…'
  const labels = value.formats.map((format) => {
    const bytes = format === 'pdf' ? value.pdfMaxFileBytes : value.textMaxFileBytes
    return `${format.toUpperCase()} ≤ ${(bytes / 1_048_576).toLocaleString()} MiB`
  })
  return `当前可用：${labels.join(' · ')}`
})

async function loadCollectionDetail() {
  collectionDetailLoading.value = true
  collectionDetailError.value = ''
  try {
    collectionDetail.value = await getCollectionDetail(props.collection.collectionId)
  } catch (error) {
    collectionDetailError.value = errorMessage(error)
  } finally {
    collectionDetailLoading.value = false
  }
}

async function loadSources(append = false) {
  if (append) loadingMore.value = true
  else loading.value = true
  sourcesError.value = ''
  try {
    const page = await listCollectionSources(props.collection.collectionId, append ? nextCursor.value ?? undefined : undefined)
    sources.value = append ? [...sources.value, ...page.items] : page.items
    nextCursor.value = page.nextCursor
  } catch (error) {
    sourcesError.value = errorMessage(error)
  } finally {
    loading.value = false
    loadingMore.value = false
  }
}

watch(() => props.collection.collectionId, () => {
  sourceCapabilities.value = null
  void getSourceCapabilities().then(value => { sourceCapabilities.value = value }).catch(() => { sourceCapabilities.value = null })
  void loadCollectionDetail()
  void loadSources()
}, { immediate: true })

function openRenameDialog() {
  renameName.value = displayCollectionName.value
  renameError.value = ''
  renameDialog.value?.showModal()
}

async function saveCollectionName() {
  const name = renameName.value.trim()
  if (!name) { renameError.value = '请输入集合名称。'; return }
  if (Array.from(name).length > 200) { renameError.value = '集合名称不能超过 200 个字符。'; return }
  if (!collectionDetail.value) { renameError.value = '集合详情尚未加载，请刷新后重试。'; return }
  renamePending.value = true
  renameError.value = ''
  try {
    const updated = await renameCollection(props.collection.collectionId, name, collectionDetail.value.version)
    collectionDetail.value = updated
    renameDialog.value?.close()
    emit('collectionUpdated', { collectionId: updated.collectionId, name: updated.name })
    emit('notify', '资料集合名称已更新')
  } catch (error) {
    renameError.value = errorMessage(error)
    if (error instanceof Error && 'status' in error && (error as { status?: number }).status === 409) void loadCollectionDetail()
  } finally {
    renamePending.value = false
  }
}

function openDeleteCollectionDialog() {
  deleteCollectionError.value = ''
  deleteCollectionDialog.value?.showModal()
}

async function confirmCollectionDeletion() {
  if (!collectionDetail.value) { deleteCollectionError.value = '集合详情尚未加载，请刷新后重试。'; return }
  deleteCollectionPending.value = true
  deleteCollectionError.value = ''
  try {
    await deleteCollection(props.collection.collectionId, collectionDetail.value.version)
    deleteCollectionDialog.value?.close()
    emit('collectionDeleted', props.collection.collectionId)
    emit('notify', '资料集合已删除')
  } catch (error) {
    deleteCollectionError.value = errorMessage(error)
    if (error instanceof Error && 'status' in error && (error as { status?: number }).status === 409) void loadCollectionDetail()
  } finally {
    deleteCollectionPending.value = false
  }
}

function openImportDialog() {
  importError.value = ''
  importDialog.value?.showModal()
}

function resetImport() {
  selectedFiles.value = []
  externalProcessingConsent.value = false
  importError.value = ''
  if (fileInput.value) fileInput.value.value = ''
}
function closeImportDialog() { importDialog.value?.close() }
function acceptFiles(files: File[]) {
  const capability = sourceCapabilities.value
  if (!capability) { importError.value = '上传配置尚未加载，请稍后重试。'; return }
  const invalid = files.filter(file => {
    const match = file.name.toLowerCase().match(/\.(pdf|txt|md|markdown)$/)
    if (!match || file.size < 1 || !capability.formats.includes(match[1]!)) return true
    const limit = match[1] === 'pdf' ? capability.pdfMaxFileBytes : capability.textMaxFileBytes
    return file.size > limit
  })
  importError.value = invalid.length ? '部分文件未添加：格式未启用或文件超过当前服务端配置的单文件上限。' : ''
  selectedFiles.value = [...selectedFiles.value, ...files.filter(file => !invalid.includes(file))]
}
function selectFile(event: Event) { acceptFiles(Array.from((event.target as HTMLInputElement).files ?? [])) }
function dropFiles(event: DragEvent) { dragging.value = false; acceptFiles(Array.from(event.dataTransfer?.files ?? [])) }
function submitImport() {
  if (!selectedFiles.value.length) { importError.value = '请先选择文件。'; return }
  if (hasPdfSelected.value && !externalProcessingConsent.value) {
    importError.value = '提交 PDF 前请确认 MinerU 公共 API 外部处理说明。'
    return
  }
  addUploads(selectedFiles.value, props.collection.collectionId, props.collection.name, externalProcessingConsent.value)
  closeImportDialog()
  emit('notify', '文件已加入上传队列')
}

function openRemoveDialog(item: CollectionSource) {
  removeTarget.value = item
  removeError.value = ''
  removeDialog.value?.showModal()
}

async function removeFromCollection() {
  const target = removeTarget.value
  if (!target) return
  removingLinkId.value = target.linkId
  removeError.value = ''
  try {
    await removeSourceFromCollection(props.collection.collectionId, target.linkId)
    sources.value = sources.value.filter((item) => item.linkId !== target.linkId)
    void loadCollectionDetail()
    removeDialog.value?.close()
    emit('notify', '已从当前集合移除，资料来源本身仍保留')
  } catch (error) {
    removeError.value = errorMessage(error)
  } finally {
    removingLinkId.value = ''
  }
}

async function openSourceDetail(item: CollectionSource) {
  const generation = ++detailGeneration
  indexRetryKey.value = ''
  sourceDetailTarget.value = item.source
  sourceDetail.value = null
  sourceText.value = null
  sourceDetailError.value = ''
  sourceTextError.value = ''
  sourceDetailLoading.value = true
  sourceDetailDialog.value?.showModal()
  try {
    const detail = await getSourceDetail(item.source.sourceId)
    if (generation !== detailGeneration || !sourceDetailDialog.value?.open) return
    sourceDetail.value = detail
    if (['queued', 'building', 'blocked'].includes(detail.indexing ?? '')) scheduleIndexPoll(item.source.sourceId, generation)
    if (detail.source.readable) {
      sourceTextLoading.value = true
      try { sourceText.value = await getSourceText(detail.source.sourceId, detail.sourceVersionId) }
      catch (error) { sourceTextError.value = errorMessage(error) }
      finally { sourceTextLoading.value = false }
    }
  } catch (error) {
    sourceDetailError.value = errorMessage(error)
  } finally {
    sourceDetailLoading.value = false
  }
}

function closeSourceDetail() {
  detailGeneration++
  if (indexPoll) clearTimeout(indexPoll)
  sourceDetail.value = null
  sourceText.value = null
}

async function downloadOriginal(item: CollectionSource) {
  if (item.source.originalAvailable === false) {
    emit('notify', '原文件当前不可用')
    return
  }
  originalDownloadId.value = item.source.sourceId
  try {
    const result = await downloadSourceOriginal(item.source.sourceId, item.selectedVersionId)
    const url = URL.createObjectURL(result.blob)
    const link = document.createElement('a')
    link.href = url
    link.download = result.fileName
    link.rel = 'noopener'
    document.body.appendChild(link)
    link.click()
    link.remove()
    window.setTimeout(() => URL.revokeObjectURL(url), 0)
    emit('notify', '原文件下载已开始')
  } catch (error) {
    emit('notify', errorMessage(error))
  } finally {
    originalDownloadId.value = ''
  }
}

async function openDeletionPreview(source: SourceSummary) {
  deletionTarget.value = source
  deletionImpact.value = null
  deletionError.value = ''
  deletionPreviewLoading.value = true
  deletionDialog.value?.showModal()
  try {
    deletionImpact.value = await previewSourceDeletion(source.sourceId)
  } catch (error) {
    deletionError.value = errorMessage(error)
  } finally {
    deletionPreviewLoading.value = false
  }
}

async function confirmPermanentDeletion() {
  if (!deletionTarget.value || !deletionImpact.value) return
  deletionPending.value = true
  deletionError.value = ''
  try {
    const status = await confirmSourceDeletion(deletionTarget.value.sourceId, deletionImpact.value.impactVersion)
    const sourceId = deletionTarget.value.sourceId
    sources.value = sources.value.filter((item) => item.source.sourceId !== sourceId)
    deletionOperation.value = { sourceId, status }
    deletionPollAttempts = 0
    deletionDialog.value?.close()
    emit('notify', '访问已撤销，资料正在后台清理')
    scheduleDeletionPoll()
  } catch (error) {
    deletionError.value = errorMessage(error)
  } finally {
    deletionPending.value = false
  }
}

function cancelDeletionPoll() {
  if (deletionPollTimer) clearTimeout(deletionPollTimer)
  deletionPollTimer = undefined
}

function scheduleDeletionPoll() {
  cancelDeletionPoll()
  const state = deletionOperation.value?.status.state
  if (!state || state === 'succeeded' || state === 'blocked' || deletionPollAttempts >= 20) return
  deletionPollTimer = setTimeout(() => { void refreshDeletionStatus(true) }, 1500)
}

async function refreshDeletionStatus(silent = false) {
  const operation = deletionOperation.value
  if (!operation) return
  deletionStatusLoading.value = true
  if (!silent) deletionStatusError.value = ''
  try {
    const status = await getSourceDeletionStatus(operation.sourceId, operation.status.deletionId)
    deletionOperation.value = { ...operation, status }
    if (status.state === 'succeeded') {
      cancelDeletionPoll()
      emit('notify', '当前接入范围内的资料清理已完成')
    } else if (status.state === 'blocked') {
      cancelDeletionPoll()
    } else {
      deletionPollAttempts += 1
      scheduleDeletionPoll()
    }
  } catch (error) {
    deletionStatusError.value = errorMessage(error)
    if (silent) {
      deletionPollAttempts += 1
      scheduleDeletionPoll()
    }
  } finally {
    deletionStatusLoading.value = false
  }
}

async function retryDeletionCleanup() {
  const operation = deletionOperation.value
  if (!operation) return
  deletionStatusLoading.value = true
  deletionStatusError.value = ''
  try {
    const status = await retrySourceDeletion(operation.sourceId, operation.status.deletionId)
    deletionOperation.value = { ...operation, status }
    deletionPollAttempts = 0
    scheduleDeletionPoll()
  } catch (error) {
    deletionStatusError.value = errorMessage(error)
  } finally {
    deletionStatusLoading.value = false
  }
}

function deletionStateLabel(state: string) {
  if (state === 'succeeded') return '当前接入范围内的清理已完成'
  if (state === 'blocked') return '清理暂停，需要重试'
  if (state === 'running') return '正在清理'
  return '已提交，等待后台清理'
}

function formatBytes(bytes: number) {
  if (bytes < 1024) return `${bytes} B`
  return bytes < 1024 * 1024 ? `${Math.round(bytes / 1024)} KB` : `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}

function formatDate(value: string) {
  return new Date(value).toLocaleString('zh-CN', { year: 'numeric', month: 'short', day: 'numeric' })
}

onUnmounted(cancelDeletionPoll)
</script>

<template>
  <section class="sources-page">
    <div class="sources-page-header">
      <div>
        <button class="back-link sources-back" type="button" @click="emit('back')">← 返回资料集合</button>
        <div class="eyebrow"><span class="eyebrow-line"></span>COLLECTION SOURCES</div>
        <h1>{{ displayCollectionName }}</h1>
        <p>导入 TXT 或 Markdown 文件。移出集合不会删除来源；彻底删除会撤销该来源在所有集合中的访问。</p>
      </div>
      <div class="sources-header-actions">
        <button class="outline-button" type="button" :disabled="collectionDetailLoading || !collectionDetail" @click="openRenameDialog">重命名</button>
        <button class="danger-button" type="button" :disabled="collectionDetailLoading || !collectionDetail" @click="openDeleteCollectionDialog">删除集合</button>
        <button class="outline-button" type="button" :disabled="loading" @click="loadSources()">刷新列表</button>
        <button class="primary-button" type="button" @click="openImportDialog">＋ 导入资料</button>
      </div>
    </div>

    <CollectionSearch :key="props.collection.collectionId" :collection-id="props.collection.collectionId" />

    <div v-if="collectionDetailError" class="source-inline-error" role="alert">
      <span>{{ collectionDetailError }}</span>
      <button class="text-button" type="button" @click="loadCollectionDetail">刷新集合详情</button>
    </div>

    <div class="source-count-strip">
      <span><strong>{{ collectionDetail?.sourceCount ?? sources.length }}</strong> 个集合来源</span>
      <span>集合归属由当前登录账号确定</span>
    </div>

    <div v-if="deletionOperation" class="deletion-status-banner" :class="`status-${deletionOperation.status.state}`" role="status">
      <div>
        <strong>{{ deletionStateLabel(deletionOperation.status.state) }}</strong>
        <p>该来源访问已撤销。当前清理任务范围不含未接入的跨模块数据。</p>
        <p v-if="deletionStatusError" class="inline-error">{{ deletionStatusError }}</p>
      </div>
      <div class="deletion-status-actions">
        <button class="outline-button" type="button" :disabled="deletionStatusLoading" @click="refreshDeletionStatus()">{{ deletionStatusLoading ? '查询中…' : '刷新状态' }}</button>
        <button v-if="deletionOperation.status.state === 'blocked'" class="primary-button" type="button" :disabled="deletionStatusLoading" @click="retryDeletionCleanup">重试清理</button>
        <button class="text-button" type="button" @click="deletionOperation = null">收起</button>
      </div>
    </div>

    <div v-if="sourcesError && sources.length === 0" class="source-state source-error" role="alert">
      <span>{{ sourcesError }}</span>
      <button v-if="sourcesError.includes('登录状态')" class="text-button" type="button" @click="emit('navigate', '/login')">前往登录 →</button>
      <button v-else class="outline-button" type="button" @click="loadSources()">重试</button>
    </div>
    <div v-else-if="loading && sources.length === 0" class="source-state" role="status"><span class="state-spinner"></span>正在加载集合来源…</div>
    <div v-else-if="sources.length === 0" class="source-empty">
      <div class="empty-collection-art"><span>▤</span><i></i><b>＋</b></div>
      <span class="small-label">SOURCES IN THIS COLLECTION</span>
      <h2>这个集合还没有资料</h2>
      <p>导入 TXT 或 Markdown 文件后，后台会登记来源并开始解析。</p>
      <button class="primary-button" type="button" @click="openImportDialog">导入第一个文件 →</button>
    </div>
    <div v-else class="source-list" aria-label="集合中的资料来源">
      <div v-if="sourcesError" class="source-inline-error" role="alert"><span>{{ sourcesError }}</span><button class="text-button" type="button" @click="loadSources()">刷新重试</button></div>
      <article v-for="item in sources" :key="item.linkId" class="source-row">
        <div class="source-file-icon" aria-hidden="true">{{ item.source.format.toUpperCase() }}</div>
        <div class="source-row-main">
          <h2>{{ item.source.title }}</h2>
          <p>{{ item.source.format.toUpperCase() }} · {{ formatBytes(item.source.byteSize) }} · 导入于 {{ formatDate(item.source.createdAt) }}</p>
          <div class="source-status-tags">
            <span :class="item.source.readable ? 'is-ready' : 'is-pending'">{{ item.source.readable ? '可阅读' : '待处理' }}</span>
            <span :class="item.source.searchable ? 'is-ready' : 'is-pending'">{{ item.source.searchable ? '可检索' : '暂不可检索' }}</span>
          </div>
        </div>
        <div class="source-row-actions">
          <button class="text-button" type="button" @click="openSourceDetail(item)">查看详情</button>
          <button class="text-button" type="button" :disabled="originalDownloadId === item.source.sourceId" @click="downloadOriginal(item)">{{ originalDownloadId === item.source.sourceId ? '下载中…' : '下载原文件' }}</button>
          <button class="text-button" type="button" :disabled="removingLinkId === item.linkId" @click="openRemoveDialog(item)">从集合移除</button>
          <button class="danger-button" type="button" @click="openDeletionPreview(item.source)">彻底删除</button>
        </div>
      </article>
      <div v-if="nextCursor" class="source-more-row">
        <button class="outline-button" type="button" :disabled="loadingMore" @click="loadSources(true)">{{ loadingMore ? '正在加载…' : '加载更多来源' }}</button>
      </div>
    </div>

    <div class="source-privacy"><span class="info-badge">i</span>来源与集合是不同对象。移出只解除当前关联；彻底删除会影响此来源关联的全部集合。</div>

    <dialog ref="importDialog" class="source-native-dialog" aria-labelledby="source-import-title" @close="resetImport">
      <section class="source-dialog-content">
        <button class="modal-close" type="button" aria-label="关闭导入窗口" @click="closeImportDialog">×</button>
        <span class="small-label">ADD A SOURCE</span>
        <h2 id="source-import-title">导入资料</h2>
        <p>上传前显示服务端当前启用的文件格式和大小限制；上传后仍由服务端核验。</p>
        <form class="source-import-form" @submit.prevent="submitImport">
          <label class="upload-dropzone" :class="{ dragging }" @dragover.prevent="dragging = true" @dragleave.prevent="dragging = false" @drop.prevent="dropFiles">
            <input id="source-file" ref="fileInput" class="upload-file-input" name="file" type="file" multiple accept=".pdf,.txt,.md,.markdown" aria-describedby="source-file-hint" @change="selectFile">
            <span class="upload-cloud" aria-hidden="true">↥</span>
            <strong>选择文件，或拖放到这里</strong>
            <span id="source-file-hint">{{ uploadLimitDescription }}</span>
            <span class="choose-files">浏览本地文件</span>
          </label>
          <ul v-if="selectedFiles.length" class="picked-files"><li v-for="(file,index) in selectedFiles" :key="index"><span><strong>{{ file.name }}</strong><small>{{ formatBytes(file.size) }}</small></span><button type="button" :aria-label="`移除${file.name}`" @click="selectedFiles.splice(index,1)">×</button></li></ul>
          <p class="upload-help">文件将逐个进入队列。关闭窗口后，可继续查看进度或取消上传。</p>
          <label v-if="hasPdfSelected" class="pdf-external-consent">
            <input v-model="externalProcessingConsent" type="checkbox" name="externalProcessingConsent">
            <span>我同意将选中的 PDF 原件发送给 MinerU 公共 API 用于解析和 OCR；供应商保留期限以当前服务条款为准，整份文件重试可能再次产生费用。</span>
          </label>
          <p v-if="importError" class="form-error" role="alert">{{ importError }}</p>
          <div class="source-dialog-actions">
            <button class="outline-button" type="button" @click="closeImportDialog">取消</button>
            <button class="primary-button" type="submit">{{ selectedFiles.length ? `加入队列（${selectedFiles.length}）` : '加入上传队列' }}</button>
          </div>
        </form>
      </section>
    </dialog>

    <dialog ref="removeDialog" class="source-native-dialog" aria-labelledby="source-remove-title" @close="removeTarget = null">
      <section class="source-dialog-content">
        <button class="modal-close" type="button" aria-label="关闭移除确认" :disabled="!!removingLinkId" @click="removeDialog?.close()">×</button>
        <span class="small-label">REMOVE FROM COLLECTION</span>
        <h2 id="source-remove-title">从当前集合移除？</h2>
        <p><strong>{{ removeTarget?.source.title }}</strong> 将从“{{ collection.name }}”中移除。来源原件及其他集合中的关联会保留。</p>
        <p v-if="removeError" class="form-error" role="alert">{{ removeError }}</p>
        <form class="source-dialog-actions" @submit.prevent="removeFromCollection">
          <button class="outline-button" type="button" :disabled="!!removingLinkId" @click="removeDialog?.close()">取消</button>
          <button class="primary-button" type="submit" :disabled="!!removingLinkId">{{ removingLinkId ? '正在移除…' : '确认移出集合' }}</button>
        </form>
      </section>
    </dialog>

    <dialog ref="deletionDialog" class="source-native-dialog source-danger-dialog" aria-labelledby="source-delete-title">
      <section class="source-dialog-content">
        <button class="modal-close" type="button" aria-label="关闭删除预览" :disabled="deletionPending" @click="deletionDialog?.close()">×</button>
        <span class="small-label">PERMANENT SOURCE DELETION</span>
        <h2 id="source-delete-title">彻底删除资料</h2>
        <p><strong>{{ deletionTarget?.title }}</strong></p>
        <p v-if="deletionPreviewLoading" class="source-progress-copy" role="status"><span class="state-spinner"></span>正在读取删除影响…</p>
        <p v-if="deletionError" class="form-error" role="alert">{{ deletionError }}</p>
        <div v-if="deletionImpact" class="deletion-impact">
          <p>确认后会立即撤销来源访问，并启动后台清理。</p>
          <ul>
            <li>影响 {{ deletionImpact.collectionIds.length }} 个集合。</li>
            <li>将清理 {{ deletionImpact.processingJobs }} 个处理任务、{{ deletionImpact.parsingRevisions }} 个解析修订。</li>
            <li>{{ deletionImpact.sharedOriginal ? '原件存在内容复用，后端会按引用状态处理。' : '该来源未检测到共享原件。' }}</li>
          </ul>
          <div v-if="unavailableScopeNames.length" class="deletion-scope-warning">
            <strong>当前后端尚未接入这些范围的清理：</strong>
            <span>{{ unavailableScopeNames.join('、') }}。本次任务不能表示它们也已删除。</span>
          </div>
          <p class="deletion-final-warning">彻底删除会移除此来源在所有集合中的关联，完成后无法通过页面恢复。</p>
        </div>
        <div class="source-dialog-actions">
          <button class="outline-button" type="button" :disabled="deletionPending" @click="deletionDialog?.close()">取消</button>
          <button class="danger-button danger-confirm" type="button" :disabled="deletionPreviewLoading || !deletionImpact || !!deletionError || deletionPending" @click="confirmPermanentDeletion">{{ deletionPending ? '正在提交…' : '确认彻底删除' }}</button>
        </div>
      </section>
    </dialog>

    <dialog ref="renameDialog" class="source-native-dialog" aria-labelledby="rename-collection-title" closedby="any">
      <section class="source-dialog-content">
        <button class="modal-close" type="button" aria-label="关闭重命名窗口" :disabled="renamePending" @click="renameDialog?.close()">×</button>
        <span class="small-label">RENAME COLLECTION</span>
        <h2 id="rename-collection-title">重命名资料集合</h2>
        <form class="source-import-form" @submit.prevent="saveCollectionName">
          <label class="field-label" for="rename-collection-name">集合名称
            <input id="rename-collection-name" v-model="renameName" name="name" type="text" maxlength="200" required autofocus>
          </label>
          <p v-if="renameError" class="form-error" role="alert">{{ renameError }}</p>
          <div class="source-dialog-actions">
            <button class="outline-button" type="button" :disabled="renamePending" @click="renameDialog?.close()">取消</button>
            <button class="primary-button" type="submit" :disabled="renamePending">{{ renamePending ? '正在保存…' : '保存名称' }}</button>
          </div>
        </form>
      </section>
    </dialog>

    <dialog ref="deleteCollectionDialog" class="source-native-dialog source-danger-dialog" aria-labelledby="delete-collection-title" closedby="any">
      <section class="source-dialog-content">
        <button class="modal-close" type="button" aria-label="关闭删除集合确认" :disabled="deleteCollectionPending" @click="deleteCollectionDialog?.close()">×</button>
        <span class="small-label">DELETE COLLECTION</span>
        <h2 id="delete-collection-title">删除资料集合</h2>
        <p><strong>{{ displayCollectionName }}</strong> 将被删除，集合与其中的关联会解除。</p>
        <p class="deletion-final-warning">来源本身不会因删除集合而彻底删除；如需彻底删除来源，请在来源列表中单独操作。</p>
        <p v-if="deleteCollectionError" class="form-error" role="alert">{{ deleteCollectionError }}</p>
        <div class="source-dialog-actions">
          <button class="outline-button" type="button" autofocus :disabled="deleteCollectionPending" @click="deleteCollectionDialog?.close()">取消</button>
          <button class="danger-button danger-confirm" type="button" :disabled="deleteCollectionPending || !collectionDetail" @click="confirmCollectionDeletion">{{ deleteCollectionPending ? '正在删除…' : '确认删除集合' }}</button>
        </div>
      </section>
    </dialog>

    <dialog ref="sourceDetailDialog" class="source-native-dialog source-detail-dialog" :class="{ 'source-detail-dialog-pdf': sourceDetail?.source.format === 'pdf' }" aria-labelledby="source-detail-title" closedby="any" @close="closeSourceDetail">
      <section class="source-dialog-content">
        <button class="modal-close" type="button" aria-label="关闭资料详情" @click="sourceDetailDialog?.close()">×</button>
        <span class="small-label">SOURCE DETAILS</span>
        <h2 id="source-detail-title">{{ sourceDetailTarget?.title ?? '资料详情' }}</h2>
        <p v-if="sourceDetailLoading" class="source-progress-copy" role="status"><span class="state-spinner"></span>正在加载资料详情…</p>
        <p v-if="sourceDetailError" class="form-error" role="alert">{{ sourceDetailError }}</p>
        <template v-if="sourceDetail">
          <div class="source-detail-grid">
            <span>格式<strong>{{ sourceDetail.source.format.toUpperCase() }}</strong></span>
            <span>大小<strong>{{ formatBytes(sourceDetail.source.byteSize) }}</strong></span>
            <span>阅读<strong>{{ sourceDetail.source.readable ? '可用' : '待处理' }}</strong></span>
            <span>检索<strong>{{ sourceDetail.source.searchable ? '可用' : '待处理' }}</strong></span>
            <span>处理状态<strong>{{ sourceDetail.processing?.state ?? '未登记' }}</strong></span>
            <span>索引状态<strong>{{ indexLabels[sourceDetail.indexing ?? ''] ?? '未知' }}</strong></span>
          </div>
          <div class="source-text-preview">
            <PdfSourcePreview v-if="sourceDetail.source.format === 'pdf'" :source-id="sourceDetail.source.sourceId" :version-id="sourceDetail.sourceVersionId" :title="sourceDetail.source.title" :byte-size="sourceDetail.source.byteSize" />
            <PdfReviewWorkspace v-if="sourceDetail.source.format === 'pdf' && sourceDetail.processing && sourceDetail.processing.state !== 'succeeded'"
              :source-id="sourceDetail.source.sourceId" :version-id="sourceDetail.sourceVersionId"
              :title="sourceDetail.source.title" :byte-size="sourceDetail.source.byteSize"
              :job-id="sourceDetail.processing.jobId" :processing-state="sourceDetail.processing.state"
              :retryable="sourceDetail.processing.retryable" @published="openSourceDetail({ source: sourceDetail.source, selectedVersionId: sourceDetail.sourceVersionId, linkId: '', kind: '', linkedAt: '', linkVersion: 0 })" />
            <p v-if="sourceDetail.indexBuild?.failureCode" role="status">{{ sourceDetail.indexBuild.failureCode === 'EMBEDDING_NOT_CONFIGURED' ? '阿里云向量模型或 API Key 尚未配置，原文仍可阅读。' : '搜索暂不可用：' + sourceDetail.indexBuild.failureCode }}</p>
            <button v-if="sourceDetail.indexBuild?.retryable" type="button" class="outline-button" :disabled="indexRetryPending" @click="retryIndex">重试搜索处理</button>
            <div class="source-text-heading"><strong>解析正文</strong><span v-if="sourceText">修订 {{ sourceText.parsingRevisionId }}</span></div>
            <p v-if="sourceTextLoading" class="source-progress-copy" role="status"><span class="state-spinner"></span>正在加载正文…</p>
            <p v-else-if="sourceTextError" class="form-error" role="alert">{{ sourceTextError }}</p>
            <PdfPublishedContent v-else-if="sourceText && sourceDetail.source.format === 'pdf' && sourceText.blocks?.length && sourceDetail.processing"
              :source-text="sourceText" :job-id="sourceDetail.processing.jobId" />
            <pre v-else-if="sourceText">{{ sourceText.text }}</pre>
            <p v-else class="source-muted-copy">当前来源尚未生成可读取正文。</p>
          </div>
        </template>
        <div class="source-dialog-actions">
          <button class="outline-button" type="button" @click="sourceDetailDialog?.close()">关闭</button>
          <button v-if="sourceDetailTarget" class="primary-button" type="button" :disabled="!sourceDetail || sourceDetail.source.originalAvailable === false || originalDownloadId === sourceDetailTarget.sourceId" @click="downloadOriginal({ source: sourceDetailTarget, selectedVersionId: sourceDetail?.sourceVersionId ?? '', linkId: '', kind: '', linkedAt: '', linkVersion: 0 })">{{ originalDownloadId === sourceDetailTarget.sourceId ? '下载中…' : '下载原文件' }}</button>
        </div>
      </section>
    </dialog>
  </section>
</template>

<style scoped>
.pdf-external-consent{display:flex;align-items:flex-start;gap:10px;padding:12px;border:1px solid #e6dfc8;border-radius:8px;background:#fbf8ed;color:#766c4f;font-size:12px;line-height:1.6}.pdf-external-consent input{width:18px;height:18px;flex:none;accent-color:#557f5a}.upload-dropzone{position:relative;display:flex;flex-direction:column;align-items:center;gap:12px;padding:28px 16px;border:1.5px dashed #b1c5ae;border-radius:12px;background:#f6f9f3;cursor:pointer;color:#42634a;text-align:center}.upload-dropzone.dragging,.upload-dropzone:focus-within{border-color:#426c50;background:#edf5e9;outline:2px solid #426c50;outline-offset:3px}.upload-file-input{position:absolute;width:1px;height:1px;clip-path:inset(50%);overflow:hidden}.upload-cloud{display:grid;place-items:center;width:48px;height:48px;border-radius:14px;background:#e5efdf;font-size:30px}.upload-dropzone strong{font-size:15px}.upload-dropzone>span:not(.upload-cloud){font-size:12px}.choose-files{padding:10px 18px;border:1px solid #c6d6bf;border-radius:8px;background:white}.picked-files{list-style:none;padding:0;margin:16px 0;max-height:200px;overflow:auto}.picked-files li{display:flex;align-items:center;justify-content:space-between;padding:12px;border-bottom:1px solid #edf0eb}.picked-files li>span{min-width:0;display:grid;gap:4px}.picked-files strong{overflow:hidden;text-overflow:ellipsis;white-space:nowrap;font-size:13px}.picked-files small{color:#67766b}.picked-files button{border:0;background:transparent;min-width:32px;min-height:32px;cursor:pointer;font-size:20px}.upload-help{color:#65736a;font-size:12px;line-height:1.7}

.sources-page { max-width: 1100px; }
.sources-page-header { display: flex; align-items: end; justify-content: space-between; gap: 24px; margin-bottom: 24px; }
.sources-back { display: inline-block; margin: 0 0 18px; padding: 4px 0; font-size: 12px; }
.sources-page-header h1 { margin: 9px 0 7px; color: #2e4035; font-size: 27px; letter-spacing: -.7px; }
.sources-page-header p { margin: 0; color: #89948c; font-size: 12px; line-height: 1.7; }
.sources-header-actions,.deletion-status-actions { display: flex; align-items: center; gap: 9px; flex: none; }
.sources-header-actions .primary-button,.sources-header-actions .outline-button,.deletion-status-actions .outline-button,.deletion-status-actions .primary-button { min-height: 40px; padding: 0 14px; font-size: 12px; }
.source-count-strip { display: flex; justify-content: space-between; gap: 14px; padding: 15px 18px; border: 1px solid #e8ede7; border-radius: 10px; background: #fff; color: #89948c; font-size: 11px; }
.source-count-strip strong { color: #548262; font-size: 15px; }
.deletion-status-banner { display: flex; align-items: center; justify-content: space-between; gap: 20px; margin-top: 16px; padding: 16px 18px; border: 1px solid #e3ebe2; border-radius: 10px; background: #f7faf6; }
.deletion-status-banner strong { color: #486a4e; font-size: 12px; }
.deletion-status-banner p { margin: 5px 0 0; color: #7e897e; font-size: 11px; line-height: 1.6; }
.deletion-status-banner.status-blocked { border-color: #ead7ce; background: #fff8f4; }
.deletion-status-banner.status-blocked strong { color: #9a5848; }
.deletion-status-banner.status-succeeded { background: #f5f9f3; }
.source-state { display: flex; align-items: center; justify-content: center; gap: 12px; min-height: 160px; margin-top: 18px; color: #89948c; font-size: 12px; }
.source-error { min-height: 100px; border: 1px solid #f0dddc; border-radius: 10px; background: #fff; color: #9b5b56; }
.source-empty { display: flex; flex-direction: column; align-items: center; justify-content: center; min-height: 310px; margin-top: 18px; padding: 35px 18px; border: 1px dashed #dce5db; border-radius: 12px; background: #fff; text-align: center; }
.source-empty h2 { margin: 12px 0 4px; color: #405345; font-size: 17px; }
.source-empty p { max-width: 420px; margin: 0 0 16px; color: #8d988f; font-size: 11px; line-height: 1.7; }
.source-list { margin-top: 16px; overflow: hidden; border: 1px solid #e8ede7; border-radius: 11px; background: #fff; }
.source-inline-error { display: flex; align-items: center; justify-content: space-between; gap: 12px; border-bottom: 1px solid #f0dddc; background: #fff8f7; padding: 11px 16px; color: #9b5b56; font-size: 10px; }
.source-row { display: flex; align-items: center; gap: 15px; padding: 17px 18px; border-bottom: 1px solid #eef1ed; }
.source-row:last-child { border-bottom: 0; }
.source-file-icon { width: 42px; height: 46px; display: grid; place-items: center; flex: none; border: 1px solid #e3eae2; border-radius: 8px; background: #f4f7f3; color: #64846a; font-size: 9px; font-weight: 700; }
.source-row-main { min-width: 0; flex: 1; }
.source-row-main h2 { overflow: hidden; margin: 0 0 5px; color: #435548; font-size: 13px; font-weight: 650; text-overflow: ellipsis; white-space: nowrap; }
.source-row-main p { margin: 0; color: #929d94; font-size: 10px; }
.source-status-tags { display: flex; flex-wrap: wrap; gap: 7px; margin-top: 9px; }
.source-status-tags span { border-radius: 12px; background: #f0f5ef; padding: 4px 7px; color: #628269; font-size: 9px; }
.source-status-tags span.is-pending { background: #f7f4eb; color: #987e49; }
.source-row-actions { display: flex; align-items: center; gap: 10px; flex: none; }
.source-row-actions .text-button,.source-row-actions .danger-button { font-size: 10px; }
.danger-button { min-height: 32px; border: 1px solid #eedbd6; border-radius: 6px; background: #fff; padding: 0 10px; color: #a15d53; font-size: 11px; cursor: pointer; }
.danger-button:hover { border-color: #ddb7af; background: #fff8f6; }
.danger-button:disabled,.outline-button:disabled,.primary-button:disabled { opacity: .55; cursor: not-allowed; }
.source-more-row { display: flex; justify-content: center; padding: 15px; border-top: 1px solid #eef1ed; }
.source-more-row .outline-button { min-height: 38px; padding: 0 14px; font-size: 11px; }
.source-privacy { margin-top: 14px; color: #929d94; font-size: 10px; line-height: 1.7; }
.source-privacy .info-badge { margin-right: 7px; }
.source-native-dialog { width: min(520px, calc(100vw - 30px)); max-height: min(85vh, 760px); overflow: auto; padding: 0; border: 1px solid #e4eae3; border-radius: 14px; background: #fff; color: #425347; box-shadow: 0 24px 80px #1d342a30; }
.source-native-dialog::backdrop { background: #24352bb0; backdrop-filter: blur(3px); }
.source-dialog-content { position: relative; padding: 28px; }
.source-dialog-content h2 { margin: 9px 0 7px; color: #33463a; font-size: 20px; }
.source-dialog-content>p { margin: 0 0 16px; color: #859188; font-size: 11px; line-height: 1.75; }
.source-dialog-content>p strong { color: #4c5e51; }
.source-dialog-content .modal-close { position: absolute; top: 15px; right: 16px; }
.source-import-form { margin-top: 20px; }
.source-import-form .field-label { display: flex; flex-direction: column; gap: 9px; color: #596a5e; font-size: 11px; }
.source-import-form input[type='file'] { width: 100%; min-height: 48px; border: 1px solid #dfe6de; border-radius: 7px; background: #fbfcfa; padding: 9px; color: #66746a; font-size: 11px; }
.source-import-form input:focus-visible { outline: 2px solid #5c956d; outline-offset: 2px; }
.field-hint { display: block; margin-top: 8px; color: #929d94; font-size: 10px; line-height: 1.6; }
.selected-file-summary { display: flex; justify-content: space-between; gap: 10px; margin-top: 14px; padding: 11px 12px; border-radius: 7px; background: #f3f7f2; color: #65776a; font-size: 10px; }
.selected-file-summary strong { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.selected-file-summary span { flex: none; }
.source-progress-copy { display: flex; align-items: center; gap: 9px; margin: 15px 0 0 !important; color: #65816a !important; }
.source-dialog-actions { display: flex; justify-content: flex-end; gap: 9px; margin-top: 20px; }
.source-dialog-actions .primary-button,.source-dialog-actions .outline-button,.source-dialog-actions .danger-button { min-height: 39px; padding: 0 14px; font-size: 11px; }
.source-dialog-actions .form-error { margin-right: auto; }
.deletion-impact { margin-top: 15px; border-top: 1px solid #edf0ed; padding-top: 14px; }
.deletion-impact>p,.deletion-impact li { color: #737f75; font-size: 11px; line-height: 1.75; }
.deletion-impact>p { margin: 0 0 7px; }
.deletion-impact ul { margin: 0 0 12px; padding-left: 18px; }
.deletion-scope-warning { display: grid; gap: 4px; border: 1px solid #eedfc8; border-radius: 8px; background: #fffaf0; padding: 11px 12px; color: #826e4a; font-size: 10px; line-height: 1.6; }
.deletion-scope-warning strong { color: #7a633a; font-size: 10px; }
.deletion-final-warning { margin-top: 12px !important; color: #9b5d52 !important; }
.danger-confirm { background: #a85f54; color: #fff; }
.danger-confirm:hover { background: #924e45; }
.inline-error { color: #a15d53 !important; }

@media (max-width: 720px) {
  .sources-page-header { align-items: flex-start; flex-direction: column; }
  .sources-header-actions { width: 100%; }
  .sources-header-actions button { flex: 1; }
  .source-count-strip,.deletion-status-banner { align-items: flex-start; flex-direction: column; }
  .source-row { align-items: flex-start; flex-wrap: wrap; }
  .source-row-main { width: calc(100% - 60px); flex: auto; }
  .source-row-actions { width: 100%; justify-content: flex-end; }
  .source-dialog-content { padding: 24px 19px; }
}

@media (prefers-reduced-motion: reduce) {
  .sources-page *, .sources-page *::before, .sources-page *::after { scroll-behavior: auto !important; transition-duration: .01ms !important; animation-duration: .01ms !important; animation-iteration-count: 1 !important; }
}

dialog:modal { overscroll-behavior: contain; }
dialog::backdrop { overflow: hidden; overscroll-behavior: contain; background: #24352d55; }
.source-detail-dialog { width: min(720px, calc(100vw - 32px)); }
.source-detail-dialog-pdf { width: min(1180px, calc(100vw - 32px)); }
.source-detail-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 9px; margin-top: 16px; }
.source-detail-grid span { display: grid; gap: 5px; padding: 10px 11px; border: 1px solid #edf1ec; border-radius: 7px; color: #929d94; font-size: 10px; }
.source-detail-grid strong { color: #55715c; font-size: 11px; font-weight: 650; }
.source-text-preview { margin-top: 15px; border-top: 1px solid #edf0ed; padding-top: 14px; }
.source-text-heading { display: flex; align-items: center; justify-content: space-between; gap: 10px; color: #5c7061; font-size: 11px; }
.source-text-heading span { color: #9aa59c; font-size: 9px; }
.source-text-preview pre { max-height: 300px; overflow: auto; margin: 10px 0 0; padding: 13px; border: 1px solid #edf0ec; border-radius: 7px; background: #fafcf9; color: #65766a; font: 11px/1.75 Consolas, monospace; white-space: pre-wrap; overflow-wrap: anywhere; }
.source-muted-copy { color: #98a39a; font-size: 10px; }
@media (max-width: 720px) {
  .source-detail-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
</style>
