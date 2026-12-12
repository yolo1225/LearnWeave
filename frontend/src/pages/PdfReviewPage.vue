<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ArrowLeft, LoaderCircle } from 'lucide-vue-next'
import { getSource } from '../api/content'
import type { SourceDetail } from '../api/types'
import PdfReviewPanel from '../components/PdfReviewPanel.vue'

const route = useRoute()
const sourceId = computed(() => String(route.params.sourceId))
const detail = ref<SourceDetail | null>(null)
const loading = ref(false)
const error = ref('')
let requestVersion = 0
async function load() {
  const version = ++requestVersion
  loading.value = true; error.value = ''; detail.value = null
  try {
    const result = await getSource(sourceId.value)
    if (version === requestVersion) detail.value = result
  } catch (cause) { if (version === requestVersion) error.value = cause instanceof Error ? cause.message : '来源无法读取。' }
  finally { if (version === requestVersion) loading.value = false }
}
watch(sourceId, load, { immediate: true })
</script>
<template>
  <section class="page-content pdf-focus-workspace">
    <div class="breadcrumb-row"><RouterLink :to="`/sources/${sourceId}`"><ArrowLeft />返回来源</RouterLink></div>
    <div class="page-heading"><div><p class="eyebrow">专注校对 · 真实接口</p><h1>{{ detail?.source.title || 'PDF 校对' }}</h1><p>原页与解析内容逐页对照，保存和发布状态以服务端结果为准。</p></div></div>
    <div v-if="loading" class="loading-panel" role="status"><LoaderCircle class="spin" />正在读取来源</div>
    <div v-else-if="error" class="notice notice-error" role="alert">{{ error }}<button class="text-button" @click="load">重试</button></div>
    <PdfReviewPanel v-else-if="detail?.source.format?.toLowerCase() === 'pdf' && detail.processing?.jobId" :source-id="sourceId" :version-id="detail.sourceVersionId" :job-id="detail.processing.jobId" @published="load" />
    <div v-else class="empty-panel"><h2>当前来源没有可校对的 PDF 任务</h2><p>返回来源查看实际处理状态。</p><RouterLink :to="`/sources/${sourceId}`" class="secondary-button">查看来源状态</RouterLink></div>
  </section>
</template>
