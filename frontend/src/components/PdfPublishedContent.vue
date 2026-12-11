<script setup lang="ts">
import { computed } from 'vue'
import { pdfReviewArtifact, type SourceText } from '../api/sources'

const props = defineProps<{ sourceText: SourceText; jobId: string }>()
const blocks = computed(() => (props.sourceText.blocks ?? []).map(block => {
  try {
    return { ...block, locator: JSON.parse(block.locator_json) as { pageNumber: number },
      payload: JSON.parse(block.payload_json) as { artifactId?: string; previewArtifactId?: string; cells?: { row: number; column: number; rowSpan: number; columnSpan: number; text: string; headerRole: string }[]; rowCount?: number; columnCount?: number } }
  } catch {
    return { ...block, locator: { pageNumber: 0 }, payload: {} }
  }
}))
</script>

<template>
  <section class="pdf-published-content" aria-label="已发布 PDF 解析修订">
    <article v-for="block in blocks" :key="block.block_id" class="pdf-published-block">
      <span class="pdf-page-label">第 {{ block.locator.pageNumber }} 页</span>
      <p v-if="block.kind === 'text' && block.body">{{ block.body }}</p>
      <img v-else-if="block.kind === 'image' && block.payload.artifactId"
        :src="pdfReviewArtifact(sourceText.sourceId, sourceText.sourceVersionId, jobId, block.payload.artifactId)"
        :alt="`来源 PDF 第 ${block.locator.pageNumber} 页的已发布图片`" loading="lazy">
      <div v-else-if="block.kind === 'table'" class="pdf-published-table" tabindex="0" role="region" :aria-label="`第 ${block.locator.pageNumber} 页表格`">
        <table v-if="block.payload.cells?.length">
          <caption>第 {{ block.locator.pageNumber }} 页表格</caption>
          <tbody>
            <tr v-for="row in block.payload.rowCount" :key="row">
              <td v-for="cell in block.payload.cells.filter(value => value.row === row - 1)" :key="`${cell.row}-${cell.column}`" :colspan="cell.columnSpan" :rowspan="cell.rowSpan">
                {{ cell.text }}
              </td>
            </tr>
          </tbody>
        </table>
        <img v-else-if="block.payload.previewArtifactId"
          :src="pdfReviewArtifact(sourceText.sourceId, sourceText.sourceVersionId, jobId, block.payload.previewArtifactId)"
          :alt="`来源 PDF 第 ${block.locator.pageNumber} 页表格预览`" loading="lazy">
        <p v-else>本表未能结构化，原 PDF 页面可供查阅。</p>
        <p v-if="!block.payload.cells?.length && block.body">{{ block.body }}</p>
      </div>
    </article>
  </section>
</template>

<style scoped>
.pdf-published-content{display:grid;gap:14px;margin-top:12px}.pdf-published-block{padding:10px;border:1px solid #e8ede7;border-radius:8px;background:#fff}.pdf-page-label{color:#718075;font-size:11px}.pdf-published-block>p,.pdf-published-table>p{white-space:pre-wrap;color:#435247;font-size:13px;line-height:1.7}.pdf-published-block img,.pdf-published-table img{display:block;max-width:100%;max-height:440px;object-fit:contain;margin:8px auto}.pdf-published-table{overflow:auto}.pdf-published-table table{width:100%;border-collapse:collapse;margin-top:8px;color:#435247;font-size:12px}.pdf-published-table caption{text-align:left;padding:6px;font-weight:650}.pdf-published-table td{border:1px solid #dce4da;padding:7px;vertical-align:top}
</style>
