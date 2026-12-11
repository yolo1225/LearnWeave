<script setup lang="ts">
import { onUnmounted, ref, watch } from 'vue'
import { getDocument, GlobalWorkerOptions, type PDFDocumentLoadingTask, type RenderTask } from 'pdfjs-dist'
import { readSourceOriginal } from '../api/sources'

const props = defineProps<{ sourceId: string; versionId: string; title: string; byteSize: number; page?: number }>()
const emit = defineEmits<{ 'update:page': [page: number] }>()
const canvas = ref<HTMLCanvasElement | null>(null)
const pageNumber = ref(props.page ?? 1)
const pageCount = ref(0)
const loading = ref(false)
const error = ref('')
let documentTask: PDFDocumentLoadingTask | undefined
let renderTask: RenderTask | undefined
let generation = 0
let download: AbortController | undefined
let renderGeneration = 0

GlobalWorkerOptions.workerSrc = new URL('pdfjs-dist/build/pdf.worker.min.mjs', import.meta.url).toString()

async function renderPage() {
  if (!documentTask || !canvas.value) return
  const currentRender = ++renderGeneration
  const currentDocument = documentTask
  renderTask?.cancel()
  const document = await currentDocument.promise
  const page = await document.getPage(pageNumber.value)
  if (currentRender !== renderGeneration || documentTask !== currentDocument || !canvas.value) return
  const maxWidth = Math.max(280, Math.min(760, canvas.value.parentElement?.clientWidth ?? 640))
  const base = page.getViewport({ scale: 1 })
  const scale = Math.min(maxWidth / base.width, 1.6)
  const viewport = page.getViewport({ scale })
  const context = canvas.value.getContext('2d', { alpha: false })
  if (!context) throw new Error('PDF_RENDER_UNAVAILABLE')
  canvas.value.width = Math.ceil(viewport.width)
  canvas.value.height = Math.ceil(viewport.height)
  renderTask = page.render({ canvas: canvas.value, canvasContext: context, viewport, background: '#ffffff' })
  try { await renderTask.promise }
  catch (cause) {
    if (cause instanceof Error && cause.name === 'RenderingCancelledException') return
    throw cause
  }
}

async function load() {
  const current = ++generation
  download?.abort()
  const controller = new AbortController()
  download = controller
  loading.value = true
  error.value = ''
  pageNumber.value = 1
  emit('update:page', 1)
  pageCount.value = 0
  renderTask?.cancel()
  await documentTask?.destroy()
  documentTask = undefined
  try {
    const data = await readSourceOriginal(props.sourceId, props.versionId, props.byteSize, controller.signal)
    if (current !== generation) return
    documentTask = getDocument({ data, enableXfa: false })
    const document = await documentTask.promise
    if (current !== generation) return
    pageCount.value = document.numPages
    await renderPage()
  } catch {
    if (current === generation) error.value = '原 PDF 暂时无法预览，请稍后重试或下载原文件。'
  } finally {
    if (current === generation) loading.value = false
  }
}

function movePage(offset: number) {
  pageNumber.value = Math.min(pageCount.value, Math.max(1, pageNumber.value + offset))
  emit('update:page', pageNumber.value)
  void renderPage().catch(() => { error.value = '当前页无法渲染，请重新加载原文件。' })
}

watch(() => [props.sourceId, props.versionId], () => { void load() }, { immediate: true })
watch(() => props.page, value => {
  if (value && value !== pageNumber.value && value <= pageCount.value) {
    pageNumber.value = value
    void renderPage().catch(() => { error.value = '当前页无法渲染，请重新加载原文件。' })
  }
})
onUnmounted(() => {
  generation++
  renderGeneration++
  download?.abort()
  renderTask?.cancel()
  void documentTask?.destroy()
})
</script>

<template>
  <section class="pdf-preview" aria-labelledby="pdf-preview-title">
    <div class="pdf-preview-toolbar">
      <h3 id="pdf-preview-title">原 PDF 页面</h3>
      <div v-if="pageCount" class="pdf-page-controls" aria-label="PDF 页面导航">
        <button type="button" :disabled="pageNumber <= 1" aria-label="上一页" @click="movePage(-1)">上一页</button>
        <span aria-live="polite">第 {{ pageNumber }} / {{ pageCount }} 页</span>
        <button type="button" :disabled="pageNumber >= pageCount" aria-label="下一页" @click="movePage(1)">下一页</button>
      </div>
    </div>
    <p v-if="loading" class="pdf-preview-state" role="status">正在加载并渲染 PDF…</p>
    <p v-else-if="error" class="pdf-preview-state" role="alert">{{ error }}</p>
    <div v-show="!loading && !error" class="pdf-canvas-scroll" tabindex="0" :aria-label="`${title}，第 ${pageNumber} 页`">
      <canvas ref="canvas" :aria-label="`${title}，第 ${pageNumber} 页的 PDF 页面图像`" />
    </div>
  </section>
</template>

<style scoped>
.pdf-preview{min-width:0;border:1px solid #e6ebe5;border-radius:9px;background:#f8faf7;overflow:hidden}.pdf-preview-toolbar{display:flex;align-items:center;justify-content:space-between;gap:12px;padding:10px 12px;border-bottom:1px solid #e6ebe5}.pdf-preview-toolbar h3{margin:0;color:#526456;font-size:12px}.pdf-page-controls{display:flex;align-items:center;gap:8px;color:#68776b;font-size:11px}.pdf-page-controls button{min-height:32px;padding:0 9px;border:1px solid #dbe4d9;border-radius:6px;background:white;color:#49634d;cursor:pointer}.pdf-page-controls button:disabled{color:#9aa49b;cursor:not-allowed}.pdf-preview-state{margin:0;padding:20px;color:#78857b;font-size:12px}.pdf-canvas-scroll{max-height:min(62vh,760px);overflow:auto;padding:12px;overscroll-behavior:contain}.pdf-canvas-scroll:focus-visible{outline:2px solid #557b5c;outline-offset:-2px}.pdf-canvas-scroll canvas{display:block;max-width:100%;height:auto;margin:0 auto;background:white;box-shadow:0 2px 10px #25352818}
</style>
