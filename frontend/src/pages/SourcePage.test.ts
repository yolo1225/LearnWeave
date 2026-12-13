import { mount, flushPromises } from '@vue/test-utils'
import { expect, it, vi } from 'vitest'
import SourcePage from './SourcePage.vue'

vi.mock('vue-router', () => ({
  useRouter: () => ({}),
  useRoute: () => ({ params: { sourceId: 'source' }, query: {} }),
}))
vi.mock('../components/PdfReviewPanel.vue', () => ({ default: { template: '<div />' } }))
vi.mock('../components/PdfOriginalPreview.vue', () => ({
  default: {
    props: ['page'],
    emits: ['update:page'],
    template: `<button class="next" @click="$emit('update:page', page + 1)">{{ page }}</button>`,
  },
}))
vi.mock('../api/content', () => ({
  getSource: vi.fn(),
}))

import { getSource } from '../api/content'

it('keeps PDF page changes on refresh and resets on a new source version', async () => {
  const detail = (sourceVersionId: string) => ({
    sourceVersionId,
    source: { sourceId: 'source', title: 'test.pdf', format: 'pdf', byteSize: 32 },
  }) as Awaited<ReturnType<typeof getSource>>
  vi.mocked(getSource).mockResolvedValue(detail('v1'))
  const page = mount(SourcePage, { global: { stubs: { RouterLink: true } } })
  try {
    await flushPromises()
    await page.get('.next').trigger('click')
    expect(page.get('.next').text()).toBe('2')
    await page.get('[aria-label="刷新来源"]').trigger('click')
    await flushPromises()
    expect(page.get('.next').text()).toBe('2')
    vi.mocked(getSource).mockResolvedValue(detail('v2'))
    await page.get('[aria-label="刷新来源"]').trigger('click')
    await flushPromises()
    expect(page.get('.next').text()).toBe('1')
  } finally {
    page.unmount()
  }
})
