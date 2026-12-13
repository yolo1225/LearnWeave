<script setup lang="ts">
import { nextTick, onUnmounted, ref, watch } from 'vue'
import { getDocument, GlobalWorkerOptions, type PDFDocumentLoadingTask, type RenderTask } from 'pdfjs-dist'
import { readOriginal } from '../api/content'
import { LoaderCircle, RefreshCw } from 'lucide-vue-next'

const props = defineProps<{ sourceId: string; versionId: string; title: string; page: number }>()
const emit = defineEmits<{ 'update:page': [value: number] }>()
const section = ref<HTMLElement | null>(null)
const scroller = ref<HTMLElement | null>(null)
const canvas = ref<HTMLCanvasElement | null>(null)
const pageCount = ref(0)
const loading = ref(false)
const error = ref('')
let documentTask: PDFDocumentLoadingTask | undefined
let renderTask: RenderTask | undefined
let controller: AbortController | undefined
let loadGeneration = 0
let renderGeneration = 0

GlobalWorkerOptions.workerSrc = new URL('pdfjs-dist/build/pdf.worker.min.mjs', import.meta.url).toString()

async function renderPage() {
  if (!documentTask || !canvas.value) return
  const generation = ++renderGeneration
  const task = documentTask
  const previousRender = renderTask
  renderTask = undefined
  previousRender?.cancel()
  if (previousRender) {
    try { await previousRender.promise } catch { /* cancelled render is expected before changing pages */ }
  }
  if (generation !== renderGeneration || task !== documentTask) return
  const document = await task.promise
  const page = await document.getPage(props.page)
  if (generation !== renderGeneration || task !== documentTask || !canvas.value) return
  const context = canvas.value.getContext('2d', { alpha: false })
  if (!context) throw new Error('PDF_RENDER_UNAVAILABLE')
  const base = page.getViewport({ scale: 1 })
  const maxWidth = Math.max(240, Math.min(900, section.value?.clientWidth ?? 600))
  const viewport = page.getViewport({ scale: Math.min(maxWidth / base.width, 1.5) })
  canvas.value.width = Math.ceil(viewport.width)
  canvas.value.height = Math.ceil(viewport.height)
  renderTask = page.render({ canvas: canvas.value, canvasContext: context, viewport, background: '#ffffff' })
  const currentRender = renderTask
  try { await currentRender.promise }
  catch (cause) { if (!(cause instanceof Error && cause.name === 'RenderingCancelledException')) throw cause }
}

let resizeObserver: ResizeObserver | undefined

async function load() {
  const generation = ++loadGeneration
  controller?.abort()
  controller = new AbortController()
  loading.value = true
  error.value = ''
  pageCount.value = 0
  renderTask?.cancel()
  renderGeneration++
  const previous = documentTask
  documentTask = undefined
  try {
    await previous?.destroy()
    if (generation !== loadGeneration) return
    const blob = await readOriginal(props.sourceId, props.versionId, controller.signal)
    if (generation !== loadGeneration) return
    const data = new Uint8Array(await blob.arrayBuffer())
    if (generation !== loadGeneration) return
    documentTask = getDocument({ data, enableXfa: false })
    const document = await documentTask.promise
    if (generation !== loadGeneration) return
    pageCount.value = document.numPages
    if (props.page > document.numPages) emit('update:page', document.numPages)
    // Mount the canvas before painting, even when the viewport size never changes.
    await nextTick()
    if (generation === loadGeneration) await renderPage()
  } catch (cause) {
    if (generation === loadGeneration) error.value = cause instanceof Error && cause.name === 'AbortError' ? '' : cause instanceof Error ? cause.message : 'PDF 原件暂时无法预览。'
  } finally { if (generation === loadGeneration) loading.value = false }
}

function movePage(delta: number) {
  const page = Math.max(1, Math.min(pageCount.value, props.page + delta))
  if (page === props.page) return
  emit('update:page', page)
}

watch(() => [props.sourceId, props.versionId], () => { void load() }, { immediate: true })
async function repaint() {
  if (!pageCount.value || loading.value) return
  error.value = ''
  const generation = loadGeneration
  try { await renderPage() }
  catch (cause) {
    if (generation === loadGeneration) error.value = cause instanceof Error ? cause.message : '当前 PDF 页面渲染失败。'
  }
}

watch(() => props.page, () => {
  if (scroller.value) scroller.value.scrollTop = 0
  void repaint()
})
watch(section, (element, previous) => {
  if (previous) resizeObserver?.unobserve(previous)
  if (!element) return
  let width = element.clientWidth
  resizeObserver = new ResizeObserver(() => {
    if (!element.clientWidth || element.clientWidth === width) return
    width = element.clientWidth
    void repaint()
  })
  resizeObserver.observe(element)
})
onUnmounted(() => { loadGeneration++; renderGeneration++; controller?.abort(); renderTask?.cancel(); resizeObserver?.disconnect(); void documentTask?.destroy() })
</script>

<template>
  <section ref="section" class="pdf-original-preview" aria-label="原 PDF 页面">
    <div class="pdf-preview-toolbar"><h3>原 PDF 页面</h3><div v-if="pageCount && !loading" class="pdf-page-controls"><button type="button" class="secondary-button" :disabled="page <= 1" @click="movePage(-1)">上一页</button><span aria-live="polite">第 {{ page }} / {{ pageCount }} 页</span><button type="button" class="secondary-button" :disabled="page >= pageCount" @click="movePage(1)">下一页</button></div></div>
    <div v-if="loading" class="pdf-preview-state"><LoaderCircle class="spin" :size="17" />正在读取并渲染原件</div>
    <div v-else-if="error" class="pdf-preview-state error-state"><span>{{ error }}</span><button type="button" class="secondary-button" @click="load"><RefreshCw :size="14" />重试</button></div>
    <div v-if="pageCount" v-show="!loading && !error" ref="scroller" class="pdf-canvas-scroll" tabindex="0" :aria-label="`${title}，第 ${page} 页`"><canvas ref="canvas" :aria-label="`${title}，第 ${page} 页的 PDF 页面图像`" /></div>
    <div v-else-if="!loading && !error" class="pdf-preview-state">PDF 页面尚未加载。</div>
  </section>
</template>
