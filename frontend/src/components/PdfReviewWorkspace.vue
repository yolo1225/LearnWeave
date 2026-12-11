<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { ApiError } from '../api/client'
import { getSourceDetail } from '../api/sources'
import { getPdfReview, pdfReviewArtifact, publishPdfReview, retryPdfProcessing,
  updatePdfReviewPage, type PdfReview } from '../api/sources'
import PdfSourcePreview from './PdfSourcePreview.vue'

const props = defineProps<{ sourceId: string; versionId: string; jobId: string;
  title: string; byteSize: number; processingState: string; retryable: boolean }>()
const emit = defineEmits<{ published: []; changed: [] }>()
const review = ref<PdfReview | null>(null)
const page = ref(1)
const loading = ref(false)
const saving = ref(false)
const publishing = ref(false)
const retrying = ref(false)
const error = ref('')
const notice = ref('')
const acknowledgeCharge = ref(false)
const taskState = ref(props.processingState)
let pollTimer: ReturnType<typeof setTimeout> | undefined
let generation = 0
const textEdits = ref<Record<string, string>>({})
const cellEdits = ref<Record<string, string>>({})
const pageBlocks = computed(() => review.value?.candidate.blocks
  .filter(block => block.locator.pageNumber === page.value) ?? [])
const pageState = computed(() => review.value?.pages.find(item => item.page_number === page.value)?.review_status ?? 'pending')
const finishedPages = computed(() => review.value?.pages.filter(item => item.review_status !== 'pending').length ?? 0)
const complete = computed(() => !!review.value && finishedPages.value === review.value.candidate.pageCount)

function cellKey(blockId: string, row: number, column: number) { return `${blockId}:${row}:${column}` }
function textValue(blockId: string, initial: string) { return textEdits.value[blockId] ?? initial }
function cellValue(blockId: string, row: number, column: number, initial: string) {
  return cellEdits.value[cellKey(blockId, row, column)] ?? initial
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    review.value = await getPdfReview(props.sourceId, props.versionId, props.jobId)
    page.value = Math.min(page.value, review.value.candidate.pageCount)
    textEdits.value = {}
    cellEdits.value = {}
  } catch (cause) {
    review.value = null
    if (cause instanceof ApiError && cause.status === 404) {
      error.value = props.processingState === 'failed'
        ? `PDF 处理失败${props.retryable ? '，可创建新的整份 PDF attempt 重试。' : '，请查看任务状态。'}`
        : '解析候选尚未就绪，页面会在候选保存后显示。'
    } else error.value = 'PDF 校对候选暂时无法读取。'
  } finally { loading.value = false }
}

async function pollTask(current: number) {
  if (current !== generation || !['queued', 'running'].includes(taskState.value)) return
  try {
    const detail = await getSourceDetail(props.sourceId)
    if (current !== generation) return
    taskState.value = detail.processing?.state ?? taskState.value
    if (taskState.value === 'awaiting_review' && !review.value) await load()
  } catch { /* 下一次读取仍从 Java 持久任务状态恢复。 */ }
  if (current === generation && (['queued', 'running'].includes(taskState.value)
      || (taskState.value === 'awaiting_review' && !review.value)))
    pollTimer = setTimeout(() => { void pollTask(current) }, 5000)
}

function goPage(next: number) {
  if (!review.value) return
  page.value = Math.min(review.value.candidate.pageCount, Math.max(1, next))
}

async function markPage(status: 'confirmed' | 'skipped') {
  if (!review.value || saving.value || pageState.value !== 'pending') return
  saving.value = true
  error.value = ''
  try {
    const blockEdits: Record<string, unknown>[] = []
    for (const block of pageBlocks.value) {
      if (Object.prototype.hasOwnProperty.call(textEdits.value, block.blockId)) {
        blockEdits.push({ blockId: block.blockId, text: textEdits.value[block.blockId] })
      }
      if (block.kind === 'table') {
        const edits = Object.entries(cellEdits.value).flatMap(([key, value]) => {
          const prefix = `${block.blockId}:`
          if (!key.startsWith(prefix)) return []
          const [row, column] = key.slice(prefix.length).split(':').map(Number)
          return [{ row, column, text: value }]
        })
        if (edits.length) blockEdits.push({ blockId: block.blockId, cells: edits })
      }
    }
    review.value = await updatePdfReviewPage(props.sourceId, props.versionId, props.jobId,
      page.value, review.value.reviewVersion, status, blockEdits)
    textEdits.value = {}
    cellEdits.value = {}
    notice.value = status === 'confirmed' ? '当前页已确认。' : '当前页已明确跳过，内容不会进入正式解析修订。'
    emit('changed')
  } catch (cause) {
    error.value = cause instanceof ApiError && cause.status === 409
      ? '校对版本已变化，请刷新当前候选后重新核对。' : '页面校对未保存，请检查后重试。'
    if (cause instanceof ApiError && cause.status === 409) await load()
  } finally { saving.value = false }
}

async function publish() {
  if (!review.value || !complete.value || publishing.value) return
  publishing.value = true
  error.value = ''
  try {
    await publishPdfReview(props.sourceId, props.versionId, props.jobId, review.value.reviewVersion)
    notice.value = '解析修订已发布，索引状态会单独更新。'
    emit('published')
  } catch (cause) {
    error.value = cause instanceof ApiError && cause.status === 409
      ? '候选版本或页面状态已变化，请刷新后重新核对。' : '正式解析修订发布失败。'
    if (cause instanceof ApiError && cause.status === 409) await load()
  } finally { publishing.value = false }
}

async function retry() {
  if (!acknowledgeCharge.value || !props.retryable || retrying.value) return
  retrying.value = true
  error.value = ''
  try {
    await retryPdfProcessing(props.sourceId, props.versionId, props.jobId)
    notice.value = '已创建新的整份 PDF 处理 attempt。刷新来源状态查看进度。'
    emit('changed')
  } catch (cause) { error.value = cause instanceof ApiError ? cause.message : '完整 PDF 重试未受理。' }
  finally { retrying.value = false }
}

watch(() => [props.sourceId, props.versionId, props.jobId, props.processingState], () => {
  generation++
  if (pollTimer) clearTimeout(pollTimer)
  review.value = null
  taskState.value = props.processingState
  void load()
  const current = generation
  if (['queued', 'running'].includes(taskState.value)) pollTimer = setTimeout(() => { void pollTask(current) }, 5000)
}, { immediate: true })
onUnmounted(() => { generation++; if (pollTimer) clearTimeout(pollTimer) })
</script>

<template>
  <section class="pdf-review" aria-labelledby="pdf-review-title">
    <header class="pdf-review-header">
      <div><h3 id="pdf-review-title">PDF 逐页校对</h3>
        <p v-if="review">已处理 {{ finishedPages }} / {{ review.candidate.pageCount }} 页；所有未完成页面须确认或跳过。</p>
        <p v-else>任务状态：{{ processingState }}</p></div>
      <button v-if="review && complete" class="primary-button" type="button" :disabled="publishing" @click="publish">
        {{ publishing ? '发布中…' : '发布解析修订' }}
      </button>
    </header>
    <p v-if="loading" class="pdf-review-state" role="status">正在读取解析候选…</p>
    <p v-if="error" class="form-error" role="alert">{{ error }}</p>
    <p v-if="notice" class="pdf-review-notice" role="status">{{ notice }}</p>
    <template v-if="review">
      <nav class="pdf-review-pages" aria-label="PDF 校对页面">
        <button type="button" :disabled="page <= 1 || saving" @click="goPage(page - 1)">上一页</button>
        <label for="pdf-review-page">页面</label>
        <input id="pdf-review-page" v-model.number="page" type="number" min="1" :max="review.candidate.pageCount" :disabled="saving" @change="goPage(page)">
        <span>/ {{ review.candidate.pageCount }} · {{ pageState === 'pending' ? '待校对' : pageState === 'confirmed' ? '已确认' : '已跳过' }}</span>
        <button type="button" :disabled="page >= review.candidate.pageCount || saving" @click="goPage(page + 1)">下一页</button>
      </nav>
      <div class="pdf-review-columns">
        <PdfSourcePreview v-model:page="page" :source-id="sourceId" :version-id="versionId"
          :title="title" :byte-size="byteSize" />
        <section class="pdf-parsed-page" aria-label="当前页解析结果">
          <h4>第 {{ page }} 页解析结果</h4>
          <p v-if="!pageBlocks.length" class="pdf-review-state">当前页没有解析块；确认或跳过由你对照原 PDF 判断。</p>
          <article v-for="block in pageBlocks" :key="block.blockId" class="pdf-review-block">
            <label v-if="block.kind === 'text'" :for="`pdf-block-${block.blockId}`">
              <span>文本块 · {{ block.providerType ?? 'text' }}</span>
              <textarea :id="`pdf-block-${block.blockId}`" :value="textValue(block.blockId, block.text)"
                :disabled="pageState !== 'pending' || saving" rows="4"
                @input="textEdits[block.blockId] = ($event.target as HTMLTextAreaElement).value" />
            </label>
            <div v-else-if="block.kind === 'image'" class="pdf-review-image">
              <img :src="pdfReviewArtifact(sourceId, versionId, jobId, block.image!.artifactId)"
                :alt="`来源 PDF 第 ${page} 页的解析图片`" loading="lazy">
              <span>图片由原 PDF 派生；请对照左侧原页判断。</span>
            </div>
            <div v-else class="pdf-review-table">
              <strong>表格 {{ block.table!.structureStatus === 'needs_review' ? '（结构待核对）' : '' }}</strong>
              <label v-for="cell in block.table!.cells" :key="`${cell.row}-${cell.column}`">
                <span>第 {{ cell.row + 1 }} 行，第 {{ cell.column + 1 }} 列</span>
                <input :value="cellValue(block.blockId, cell.row, cell.column, cell.text)"
                  :disabled="pageState !== 'pending' || saving"
                  @input="cellEdits[cellKey(block.blockId, cell.row, cell.column)] = ($event.target as HTMLInputElement).value">
              </label>
              <p v-if="block.table!.structureStatus === 'needs_review'">供应商未返回可靠单元格结构；可将核对结果录入为文本，或跳过本页。</p>
              <label v-if="block.table!.structureStatus === 'needs_review'" :for="`pdf-block-${block.blockId}`">
                <span>人工核对后的表格内容</span>
                <textarea :id="`pdf-block-${block.blockId}`" :value="textValue(block.blockId, block.text)"
                  :disabled="pageState !== 'pending' || saving" rows="4"
                  @input="textEdits[block.blockId] = ($event.target as HTMLTextAreaElement).value" />
              </label>
            </div>
          </article>
          <div v-if="pageState === 'pending'" class="pdf-review-actions">
            <button type="button" class="outline-button" :disabled="saving" @click="markPage('skipped')">跳过此页</button>
            <button type="button" class="primary-button" :disabled="saving" @click="markPage('confirmed')">
              {{ saving ? '保存中…' : '保存修改并确认此页' }}
            </button>
          </div>
        </section>
      </div>
    </template>
    <section v-else-if="taskState === 'failed' && retryable" class="pdf-retry">
      <label><input v-model="acknowledgeCharge" type="checkbox">重新提交完整 PDF，可能再次产生 MinerU 费用。</label>
      <button type="button" class="outline-button" :disabled="!acknowledgeCharge || retrying" @click="retry">
        {{ retrying ? '提交中…' : '完整文档重试' }}
      </button>
    </section>
  </section>
</template>

<style scoped>
.pdf-review{margin-top:16px;padding:14px;border:1px solid #e3eae2;border-radius:10px;background:#fbfcfa}.pdf-review-header,.pdf-review-pages,.pdf-review-actions{display:flex;align-items:center;justify-content:space-between;gap:10px}.pdf-review-header h3{margin:0;color:#465a4a;font-size:15px}.pdf-review-header p,.pdf-review-state,.pdf-review-notice{color:#7a887c;font-size:12px;line-height:1.6}.pdf-review-pages{justify-content:flex-start;margin:12px 0;padding:9px;border-block:1px solid #e8ede7}.pdf-review-pages input{width:72px;min-height:34px;border:1px solid #d5dfd4;border-radius:6px;padding:5px}.pdf-review-pages button{min-height:34px}.pdf-review-columns{display:grid;grid-template-columns:minmax(0,1fr) minmax(0,1fr);gap:14px;align-items:start}.pdf-parsed-page{min-width:0;max-height:70vh;overflow:auto;padding:12px;border:1px solid #e6ebe5;border-radius:8px;background:#fff}.pdf-parsed-page h4{margin:0 0 10px;color:#526456}.pdf-review-block{padding:10px 0;border-top:1px solid #edf0ec}.pdf-review-block label,.pdf-review-table label{display:grid;gap:6px;color:#718075;font-size:11px}.pdf-review-block textarea,.pdf-review-table input{width:100%;border:1px solid #dce5da;border-radius:6px;padding:8px;color:#435247;font:inherit;font-size:12px;line-height:1.6}.pdf-review-image{display:grid;gap:7px}.pdf-review-image img{max-width:100%;max-height:280px;object-fit:contain;background:#f7f8f5}.pdf-review-image span,.pdf-review-table p{color:#7d897f;font-size:11px}.pdf-review-table{display:grid;gap:8px}.pdf-review-actions{justify-content:flex-end;margin-top:12px}.pdf-review-notice{color:#547a58}.pdf-retry{display:flex;flex-wrap:wrap;align-items:center;gap:12px}.pdf-retry label{display:flex;align-items:center;gap:8px;color:#75694e;font-size:12px}@media(max-width:820px){.pdf-review-columns{grid-template-columns:1fr}.pdf-parsed-page{max-height:none}}
</style>
