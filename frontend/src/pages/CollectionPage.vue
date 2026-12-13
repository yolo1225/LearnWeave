<script setup lang="ts">
import FileInput from '../components/ui/FileInput.vue'
import Checkbox from '../components/ui/Checkbox.vue'
import Input from '../components/ui/Input.vue'
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ApiError } from '../api/client'
import { cancelUpload, capabilities, completeUpload, deleteCollection, getCollection, listSources, prepareUpload, removeSourceLink, renameCollection, uploadStatus } from '../api/content'
import { uploadSigned } from '../api/client'
import type { CollectionDetail, SourceItem } from '../api/types'
import { AlertCircle, ArrowRight, FileText, FolderOpen, LoaderCircle, Plus, RefreshCw, Search, Trash2, UploadCloud, X } from 'lucide-vue-next'
import ConfirmDialog from '../components/ui/ConfirmDialog.vue'

interface UploadItem { key: string; file: File; state: string; detail: string; uploadId?: string; controller?: AbortController }

const route = useRoute()
const router = useRouter()
const collectionId = computed(() => String(route.params.collectionId))
const collection = ref<CollectionDetail | null>(null)
const sourceFilter = ref('')
const visibleSources = computed(() => sources.value.filter(item =>
  item.source.title.toLowerCase().includes(sourceFilter.value.trim().toLowerCase()),
))
const sources = ref<SourceItem[]>([])
const cursor = ref<string | null>(null)
const capabilitiesValue = ref<{ formats: string[]; pdfMaxFileBytes: number; textMaxFileBytes: number } | null>(null)
const capabilitiesError = ref('')
const loading = ref(true)
const error = ref('')
const busy = ref(false)
const renameMode = ref(false)
const rename = ref('')
const dragOver = ref(false)
const consent = ref(false)
const requiresExternalConsent = computed(() => queue.value.some((item) => item.file.name.toLowerCase().endsWith('.pdf') && item.state !== '已取消'))
const queue = ref<UploadItem[]>([])
const uploadMessage = ref('')
const deleteCollectionOpen = ref(false)
const unlinkTarget = ref<SourceItem | null>(null)
const dialogOpen = computed(() => deleteCollectionOpen.value || unlinkTarget.value !== null)
const dialogTitle = computed(() => deleteCollectionOpen.value ? `删除集合“${collection.value?.name || ''}”？` : `从集合移除“${unlinkTarget.value?.source.title || ''}”？`)
const dialogDescription = computed(() => deleteCollectionOpen.value ? '集合删除后，其中的来源仍然保留。此操作会按当前集合版本提交。' : '该操作仅移除此集合关联，不会删除来源原件、正文或其他集合中的关联。')
let pollTimer: number | undefined

async function refresh() {
  error.value = ''
  loading.value = true
  try {
    const [detail, page] = await Promise.all([getCollection(collectionId.value), listSources(collectionId.value)])
    collection.value = detail
    rename.value = detail.name
    sources.value = page.items
    cursor.value = page.nextCursor
    try { capabilitiesValue.value = await capabilities(); capabilitiesError.value = '' }
    catch (cause) { capabilitiesValue.value = null; capabilitiesError.value = cause instanceof Error ? cause.message : '上传能力暂时不可用。' }
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '集合资料读取失败。'
    if (cause instanceof ApiError && cause.status === 401) await router.replace('/login')
  } finally { loading.value = false }
}

async function loadMore() {
  if (!cursor.value || busy.value) return
  busy.value = true
  try { const page = await listSources(collectionId.value, cursor.value); sources.value.push(...page.items); cursor.value = page.nextCursor }
  catch (cause) { error.value = cause instanceof Error ? cause.message : '下一页读取失败。' }
  finally { busy.value = false }
}

async function saveRename() {
  if (!collection.value || !rename.value.trim() || busy.value) return
  busy.value = true
  error.value = ''
  try { collection.value = await renameCollection(collectionId.value, rename.value.trim(), collection.value.version); renameMode.value = false }
  catch (cause) { error.value = cause instanceof Error ? cause.message : '集合改名失败。' }
  finally { busy.value = false }
}

function handleCollectionDialogOpen(open: boolean) {
  if (!open && !busy.value) { deleteCollectionOpen.value = false; unlinkTarget.value = null }
}

async function removeCollection() {
  if (!collection.value) return
  deleteCollectionOpen.value = true
}

async function performCollectionDelete() {
  if (!collection.value) return
  deleteCollectionOpen.value = false
  busy.value = true
  try { await deleteCollection(collectionId.value, collection.value.version); await router.replace('/library') }
  catch (cause) { error.value = cause instanceof Error ? cause.message : '集合删除失败。' }
  finally { busy.value = false }
}

async function unlink(item: SourceItem) {
  unlinkTarget.value = item
}

async function performUnlink() {
  const target = unlinkTarget.value
  if (!target) return
  unlinkTarget.value = null
  try { await removeSourceLink(collectionId.value, target.linkId); sources.value = sources.value.filter((entry) => entry.linkId !== target.linkId); if (collection.value) collection.value.sourceCount = Math.max(0, collection.value.sourceCount - 1) }
  catch (cause) { error.value = cause instanceof Error ? cause.message : '移除来源失败。' }
}

function chooseFiles(files: FileList | File[]) {
  if (!capabilitiesValue.value) { uploadMessage.value = '正在读取服务端上传能力，请稍后重试。'; return }
  const accepted = Array.from(files)
  for (const file of accepted) {
    const ext = file.name.split('.').pop()?.toLowerCase() || ''
    const max = ext === 'pdf' ? capabilitiesValue.value.pdfMaxFileBytes : capabilitiesValue.value.textMaxFileBytes
    if (!capabilitiesValue.value.formats.includes(ext)) { uploadMessage.value = `${file.name}：服务当前未开放此文件类型。`; continue }
    if (file.size <= 0 || file.size > max) { uploadMessage.value = `${file.name}：文件大小超出服务端当前限制（${formatBytes(max)}）。`; continue }
    queue.value.push({ key: crypto.randomUUID(), file, state: '等待上传', detail: '等待确认授权并传输' })
  }
}

async function processUpload(item: UploadItem) {
  if (item.file.name.toLowerCase().endsWith('.pdf') && !consent.value) { item.state = '等待授权'; item.detail = '确认 PDF 外部处理授权后再开始'; return }
  item.state = '申请上传'
  item.detail = '正在向服务申请一次性上传授权'
  try {
    const prepared = await prepareUpload(collectionId.value, item.file, item.key)
    item.uploadId = prepared.uploadId
    item.state = '上传中'
    item.detail = '正在将文件传到受控存储'
    item.controller = new AbortController()
    const response = await uploadSigned(prepared.upload.url, prepared.upload.method, prepared.upload.headers, item.file, item.controller.signal)
    if (!response.ok) throw new Error(`文件传输失败（HTTP ${response.status}）`)
    item.state = '确认上传'
    item.detail = '服务正在核验文件并创建来源'
    const published = await completeUpload(collectionId.value, item.uploadId)
    item.state = '处理中'
    item.detail = '文件已登记；服务端处理状态正在读取'
    await refresh()
    if (published.processing?.jobId) {
      const source = sources.value.find((entry) => entry.source.sourceId === published.sourceId)
      if (source) { item.state = '已接收'; item.detail = `来源已创建：${source.source.title}` }
      else { item.state = '已接收'; item.detail = '来源已创建，可在列表查看处理状态' }
    }
  } catch (cause) {
    if (item.uploadId) {
      item.state = '取消待确认'
      item.detail = cause instanceof Error ? cause.message : '上传结果未确认，正在申请撤销登记。'
      try { const status = await cancelUpload(collectionId.value, item.uploadId); item.state = status.state; item.detail = status.slotReleased ? '服务已确认取消并释放登记名额' : '取消请求已受理，服务尚未确认最终状态' }
      catch { item.detail = '取消尚未确认，可重试；服务端会在授权超时后清理。' }
    } else { item.state = '失败'; item.detail = cause instanceof Error ? cause.message : '无法创建上传登记。' }
  }
}

async function startQueue() {
  if ((requiresExternalConsent.value && !consent.value) || busy.value) return
  busy.value = true
  uploadMessage.value = ''
  for (const item of queue.value) if (item.state === '等待上传' || item.state === '失败') await processUpload(item)
  busy.value = false
}

async function cancel(item: UploadItem) {
  item.controller?.abort()
  if (!item.uploadId) { item.state = '已取消'; item.detail = '本地等待项已移除'; return }
  item.state = '取消待确认'
  try { const status = await cancelUpload(collectionId.value, item.uploadId); item.state = status.state; item.detail = status.slotReleased ? '服务已确认取消' : '取消处理中，名额尚未确认释放' }
  catch (cause) { item.detail = cause instanceof Error ? cause.message : '取消尚未确认，请重试。' }
}

async function pollQueue() {
  for (const item of queue.value) {
    if (!item.uploadId || item.state === '已取消' || item.state === '失败') continue
    try {
      const status = await uploadStatus(collectionId.value, item.uploadId)
      if (status.result) { item.state = '已完成'; item.detail = status.result.reused ? '来源已存在并复用' : '来源已创建，可查看解析状态' }
      else if (status.state === 'cancelled') { item.state = '已取消'; item.detail = '服务确认上传已取消' }
      else if (status.state === 'failed' || status.state === 'expired') { item.state = status.state === 'expired' ? '已过期' : '失败'; item.detail = status.cleanupState || status.state }
      else if (item.state === '取消待确认') item.detail = `取消请求处理中 · ${status.state}`
    } catch { /* transient status lookup: retain current state */ }
  }
}

function formatBytes(value: number) { return value < 1024 * 1024 ? `${Math.ceil(value / 1024)} KB` : `${(value / 1024 / 1024).toFixed(0)} MB` }
function statusClass(state: string) { return /失败|错误|取消待确认/.test(state) ? 'status-danger' : /处理中|上传中|确认|申请/.test(state) ? 'status-progress' : /完成|接收|取消/.test(state) ? 'status-success' : '' }

onMounted(() => { void refresh(); pollTimer = window.setInterval(() => { void pollQueue() }, 4000) })
onUnmounted(() => { if (pollTimer) window.clearInterval(pollTimer) })
</script>

<template>
  <section class="page-content collection-workspace">
    <div class="breadcrumb-row"><RouterLink to="/library">资料库</RouterLink><span>/</span><span>{{ collection?.name || '集合' }}</span></div>
    <div class="page-heading collection-heading"><div v-if="collection && !renameMode"><h1>{{ collection.name }}</h1><p>{{ collection.sourceCount }} 个来源 · 创建于 {{ new Date(collection.createdAt).toLocaleDateString() }}</p></div><form v-else-if="collection" class="rename-form" @submit.prevent="saveRename"><label for="rename">集合名称</label><Input id="rename" v-model="rename" maxlength="100" required /><button class="primary-button" :disabled="busy">保存</button><button type="button" class="secondary-button" @click="renameMode = false">取消</button></form><div v-else><h1>资料集合</h1></div><div class="heading-actions"><RouterLink v-if="collection" class="secondary-button" :to="`/search/${collectionId}`"><Search :size="15" />搜索集合</RouterLink><button v-if="collection && !renameMode" class="secondary-button" @click="renameMode = true">重命名</button><button v-if="collection" class="icon-control danger-control" aria-label="删除集合" title="删除集合" @click="removeCollection"><Trash2 :size="17" /></button><button class="secondary-button" :disabled="loading" @click="refresh"><RefreshCw :size="15" />刷新</button></div></div>
    <div v-if="error" class="notice notice-error page-notice" role="alert"><AlertCircle :size="16" />{{ error }}<button class="text-button" @click="refresh">重试</button></div>
    <div v-if="loading" class="loading-panel"><LoaderCircle class="spin" :size="20" />正在读取集合与来源</div>
    <template v-else-if="collection">
      <div class="collection-body">
        <section class="upload-panel" :class="{ 'drag-over': dragOver }" @dragover.prevent="dragOver = true" @dragleave.prevent="dragOver = false" @drop.prevent="dragOver = false; chooseFiles($event.dataTransfer?.files || [])">
          <div class="upload-panel-heading"><div><h2>添加学习资料</h2><p>支持服务端当前开放的 TXT、Markdown{{ capabilitiesValue?.formats.includes('pdf') ? ' 与 PDF' : '' }} 格式。</p></div><label class="secondary-button file-picker"><Plus :size="15" />选择文件<FileInput multiple accept=".txt,.md,.markdown,.pdf" @change="chooseFiles(($event.target as HTMLInputElement).files || []); ($event.target as HTMLInputElement).value = ''" /></label></div>
          <div v-if="requiresExternalConsent" class="consent-line"><Checkbox id="external-consent" v-model="consent" /><label for="external-consent">我授权服务按已配置流程处理 PDF；必要内容可能发送给已配置的外部处理服务。</label></div>
          <div v-if="capabilitiesError" class="notice notice-error inline-capability-error">上传能力暂不可用：{{ capabilitiesError }}<button class="text-button" @click="refresh">重试</button></div><div v-else-if="!capabilitiesValue" class="inline-state"><LoaderCircle class="spin" :size="15" />正在读取当前上传能力</div>
          <div v-if="uploadMessage" class="field-error">{{ uploadMessage }}</div>
          <div v-if="queue.length" class="upload-queue">
            <div v-for="item in queue" :key="item.key" class="upload-queue-row"><span class="queue-file-icon"><FileText :size="16" /></span><div class="queue-copy"><strong>{{ item.file.name }}</strong><small>{{ formatBytes(item.file.size) }} · {{ item.detail }}</small></div><span class="state-pill" :class="statusClass(item.state)">{{ item.state }}</span><button class="icon-control compact-control" :aria-label="`取消 ${item.file.name}`" @click="cancel(item)"><X :size="16" /></button></div>
            <button class="primary-button" :disabled="busy || !consent" @click="startQueue"><LoaderCircle v-if="busy" class="spin" :size="15" /><UploadCloud v-else :size="16" />{{ busy ? '正在处理队列…' : '开始上传' }}</button>
            <p v-if="requiresExternalConsent && !consent" class="field-hint">确认 PDF 外部处理授权后才能开始上传。</p>
          </div>
          <div v-else class="drop-hint"><UploadCloud :size="17" /><span>拖放文件到此处，或选择文件</span></div>
        </section>

        <section class="sources-section">
          <div class="section-heading-row"><div><h2>来源</h2><p>处理、可读性和索引状态以服务返回为准。</p></div></div>
          <div v-if="sources.length" class="local-filter">
            <Input v-model="sourceFilter" type="search" placeholder="筛选已加载来源" aria-label="按名称筛选已加载来源" />
            <span role="status">{{ visibleSources.length }} / {{ sources.length }} 个来源</span>
          </div>
          <div v-if="sources.length" class="source-table"><p v-if="!visibleSources.length" class="reader-empty">已加载的来源中没有匹配项。<button class="text-button" @click="sourceFilter = ''">清除筛选</button></p><div class="source-table-head"><span>名称</span><span>类型</span><span>处理与读取</span><span>索引</span><span></span></div><article v-for="item in visibleSources" :key="item.source.sourceId" class="source-row"><RouterLink class="source-title" :to="`/sources/${item.source.sourceId}`"><span class="source-file-icon"><FileText :size="17" /></span><span><strong>{{ item.source.title }}</strong><small>{{ formatBytes(item.source.byteSize) }} · {{ new Date(item.linkedAt).toLocaleDateString() }}</small></span></RouterLink><span class="source-kind">{{ item.source.format?.toUpperCase() || item.source.kind }}</span><span class="source-state"><span class="state-dot" :class="item.source.readable ? 'dot-green' : 'dot-amber'"></span>{{ item.source.readable ? '可读' : '处理中或不可读' }}</span><span class="source-state"><span class="state-dot" :class="item.source.searchable ? 'dot-green' : 'dot-gray'"></span>{{ item.source.searchable ? '可搜索' : '待索引' }}</span><button class="icon-control compact-control" :aria-label="`从集合移除 ${item.source.title}`" @click="unlink(item)"><Trash2 :size="16" /></button></article><button v-if="cursor" class="load-more-button" :disabled="busy" @click="loadMore">{{ busy ? '正在读取…' : '加载更多来源' }} <ArrowRight :size="14" /></button></div>
          <div v-else class="empty-panel compact-empty"><div class="empty-symbol"><FolderOpen :size="20" /></div><h3>这个集合还没有来源</h3><p>选择文件并确认处理授权，即可向集合添加资料。</p></div>
        </section>
      </div>
    </template>
    <ConfirmDialog :open="dialogOpen" :title="dialogTitle" :description="dialogDescription" :destructive="deleteCollectionOpen" :confirm-text="deleteCollectionOpen ? '删除集合' : '移除来源'" @update:open="handleCollectionDialogOpen" @confirm="deleteCollectionOpen ? performCollectionDelete() : performUnlink()" />
  </section>
</template>
