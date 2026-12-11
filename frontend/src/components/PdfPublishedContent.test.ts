import { describe, expect, it } from 'vitest'
import { createSSRApp } from 'vue'
import { renderToString } from 'vue/server-renderer'
import PdfPublishedContent from './PdfPublishedContent.vue'
import type { SourceText } from '../api/sources'

describe('已发布 PDF 表格展示', () => {
  it('结构化表格不重复展示检索文本，并保留合并单元格', async () => {
    const sourceText = { sourceId: 'source', sourceVersionId: 'version', blocks: [{
      block_id: 'table', kind: 'table', body: '检索用重复文本',
      locator_json: JSON.stringify({ pageNumber: 5 }),
      payload_json: JSON.stringify({ rowCount: 1, cells: [
        { row: 0, column: 0, rowSpan: 2, columnSpan: 3, text: '可见单元格' },
      ] }),
    }] } as unknown as SourceText
    const html = await renderToString(createSSRApp(PdfPublishedContent, { sourceText, jobId: 'job' }))
    expect(html).toContain('可见单元格')
    expect(html).toContain('rowspan="2"')
    expect(html).not.toContain('检索用重复文本')
  })
})
