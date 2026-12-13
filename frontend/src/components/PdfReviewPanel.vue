<script setup lang="ts">
import Input from './ui/Input.vue'
import Textarea from './ui/Textarea.vue'
import { computed, onMounted, ref, watch } from 'vue'
import { getPdfReview, pdfArtifactUrl, publishPdfReview, savePdfPage } from '../api/content'
import type { PdfReview } from '../api/types'
import { AlertCircle, ArrowRight, Check, LoaderCircle, RefreshCw, Send } from 'lucide-vue-next'
import PdfOriginalPreview from './PdfOriginalPreview.vue'

const props = defineProps<{ sourceId: string; versionId: string; jobId: string }>()
const emit = defineEmits<{ published: [] }>()
const review = ref<PdfReview | null>(null)
const mobileView = ref<'original' | 'candidate'>('original')
const pageNumber = ref(1)
const loading = ref(true)
const saving = ref(false)
const publishing = ref(false)
const error = ref('')
const imageErrors = ref<string[]>([])
const drafts = ref<Record<string, string>>({})
const cellDrafts = ref<Record<string, string>>({})
const pageCount = computed(() => Number(review.value?.candidate.pageCount || 0))
const blocks = computed(() => ((review.value?.candidate.blocks as Array<Record<string, unknown>> | undefined) || []).filter((block) => Number((block.locator as Record<string, unknown> | undefined)?.pageNumber) === pageNumber.value))
const artifacts = computed(() => ((review.value?.candidate.artifacts as Array<Record<string, unknown>> | undefined) || []).filter((item) => Number(item.pageNumber) === pageNumber.value))
const pageState = computed(() => ((review.value?.candidate.pages as Array<Record<string, unknown>> | undefined) || [])[pageNumber.value - 1])
const pendingCount = computed(() => ((review.value?.candidate.pages as Array<Record<string, unknown>> | undefined) || []).filter((page) => page.reviewStatus === 'pending').length)

async function load() {
  loading.value = true
  error.value = ''
  try { review.value = await getPdfReview(props.sourceId, props.versionId, props.jobId); pageNumber.value = Math.min(pageNumber.value, Math.max(1, pageCount.value)); drafts.value = {}; cellDrafts.value = {} }
  catch (cause) { error.value = cause instanceof Error ? cause.message : 'PDF 校对内容暂时无法读取。' }
  finally { loading.value = false }
}

function textOf(block: Record<string, unknown>) {
  const id = String(block.blockId)
  return drafts.value[id] ?? String(block.text || '')
}

function cellsOf(block: Record<string, unknown>) {
  return ((block.table as { cells?: Array<{ row: number; column: number; text: string }> } | undefined)?.cells || []).map((cell) => ({
    row: cell.row,
    column: cell.column,
    text: cellDrafts.value[`${block.blockId}:${cell.row}:${cell.column}`] ?? cell.text,
  }))
}

async function save(status: 'confirmed' | 'skipped') {
  if (!review.value || !pageState.value || pageState.value.reviewStatus !== 'pending' || saving.value) return
  saving.value = true
  error.value = ''
  try {
    const blockEdits: Array<Record<string, unknown>> = []
    for (const block of blocks.value) {
      const id = String(block.blockId)
      const value = drafts.value[id]
      if (value === undefined || value === String(block.text || '')) continue
      if (block.kind === 'table' && (block.table as Record<string, unknown>)?.structureStatus !== 'needs_review') {
        continue
      }
      blockEdits.push({ blockId: id, text: value })
    }
    for (const block of blocks.value) {
      if (block.kind !== 'table') continue
      const cells = cellsOf(block).filter((cell) => cellDrafts.value[`${block.blockId}:${cell.row}:${cell.column}`] !== undefined)
      if (cells.length) blockEdits.push({ blockId: String(block.blockId), cells })
    }
    review.value = await savePdfPage(props.sourceId, props.versionId, props.jobId, pageNumber.value, { expectedVersion: review.value.reviewVersion, reviewStatus: status, blockEdits })
    drafts.value = {}
  } catch (cause) { error.value = cause instanceof Error ? cause.message : '页面校对未保存。' }
  finally { saving.value = false }
}

async function publish() {
  if (!review.value || pendingCount.value || publishing.value) return
  publishing.value = true
  error.value = ''
  try { await publishPdfReview(props.sourceId, props.versionId, props.jobId, review.value.reviewVersion); emit('published') }
  catch (cause) { error.value = cause instanceof Error ? cause.message : '解析修订发布失败。' }
  finally { publishing.value = false }
}

watch(() => [props.sourceId, props.versionId, props.jobId], () => { void load() })
onMounted(load)
</script>

<template>
  <section class="pdf-review-panel">
    <div class="section-heading-row"><div><h2>逐页核对</h2><p>确认或跳过全部页面后再发布修订。</p></div><div class="heading-actions"><button class="secondary-button" :disabled="loading" @click="load"><RefreshCw :size="14" />刷新</button><button class="primary-button" :disabled="publishing || loading || pendingCount > 0" @click="publish"><LoaderCircle v-if="publishing" class="spin" :size="14" /><Send v-else :size="14" />发布解析修订</button></div></div>
    <div v-if="error" class="notice notice-error page-notice" role="alert"><AlertCircle :size="16" />{{ error }}<button class="text-button" @click="load">重试读取</button></div>
    <div v-if="loading" class="loading-panel"><LoaderCircle class="spin" :size="18" />正在读取待校对页</div>
    <template v-else-if="review">
      <div class="review-toolbar"><button class="icon-control compact-control" aria-label="上一页" :disabled="pageNumber <= 1" @click="pageNumber--"><ArrowLeft :size="16" /></button><label>第 <Input v-model.number="pageNumber" type="number" min="1" :max="pageCount" /> / {{ pageCount }} 页</label><button class="icon-control compact-control" aria-label="下一页" :disabled="pageNumber >= pageCount" @click="pageNumber++"><ArrowRight :size="16" /></button><span class="review-count">{{ pendingCount }} 页待校对</span><span class="review-status" :class="pageState?.reviewStatus === 'pending' ? 'status-progress' : 'status-success'">{{ pageState?.reviewStatus === 'pending' ? '待校对' : pageState?.reviewStatus === 'confirmed' ? '已确认' : '已跳过' }}</span></div>
      <div class="review-switch" role="group" aria-label="校对视图">
        <button :aria-pressed="mobileView === 'original'" @click="mobileView = 'original'">原件</button>
        <button :aria-pressed="mobileView === 'candidate'" @click="mobileView = 'candidate'">解析内容</button>
      </div>
      <div class="review-columns" :data-view="mobileView"><div class="review-original"><PdfOriginalPreview :source-id="sourceId" :version-id="versionId" :title="String(review.candidate.fileName || '学习资料')" :page="pageNumber" @update:page="pageNumber = $event" /><div v-if="artifacts.length" class="derived-artifacts"><h4>解析派生预览</h4><img v-for="artifact in artifacts" :key="String(artifact.artifactId)" :src="pdfArtifactUrl(sourceId, versionId, jobId, String(artifact.artifactId))" :alt="`PDF 第 ${pageNumber} 页派生预览`" @error="imageErrors.push(String(artifact.artifactId))" /><p v-if="imageErrors.length" class="field-error">部分派生预览无法读取，请刷新后重试。</p></div></div><div class="review-candidate"><h3>解析内容</h3><div v-if="blocks.length" class="review-blocks"><div v-for="block in blocks" :key="String(block.blockId)" class="review-block"><span>{{ block.kind === 'table' ? '表格' : block.kind === 'image' ? '图像说明' : '文本' }} · {{ block.blockId }}</span><div v-if="block.kind === 'table' && (block.table as Record<string, unknown>)?.structureStatus !== 'needs_review'" class="review-table-cells"><label v-for="cell in cellsOf(block)" :key="`${cell.row}:${cell.column}`"><span>行 {{ cell.row + 1 }} · 列 {{ cell.column + 1 }}</span><Input :value="cell.text" :disabled="pageState?.reviewStatus !== 'pending'" @input="cellDrafts[`${block.blockId}:${cell.row}:${cell.column}`] = ($event.target as HTMLInputElement).value" /></label></div><Textarea v-else :value="textOf(block)" :disabled="pageState?.reviewStatus !== 'pending'" rows="4" @input="drafts[String(block.blockId)] = ($event.target as HTMLTextAreaElement).value"></Textarea></div></div><div v-else class="reader-empty">此页没有解析文本块；可确认页面状态或跳过。</div></div></div>
      <div class="review-actions"><span>保存时会检查校对版本，冲突后请刷新再修改。</span><div><button class="secondary-button" :disabled="saving || pageState?.reviewStatus !== 'pending'" @click="save('skipped')">{{ saving ? '正在保存…' : '跳过此页' }}</button><button class="primary-button" :disabled="saving || pageState?.reviewStatus !== 'pending'" @click="save('confirmed')"><LoaderCircle v-if="saving" class="spin" :size="14" /><Check v-else :size="14" />确认此页</button></div></div>
      <div v-if="pendingCount === 0" class="notice"><Check :size="15" />所有页面均已确认或跳过；发布会生成不可变解析修订并请求索引。</div>
    </template>
  </section>
</template>
