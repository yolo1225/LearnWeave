import { flushPromises, mount } from '@vue/test-utils'
import { expect, it, vi } from 'vitest'
import { citation } from '../api/content'
import SearchPage from './SearchPage.vue'

vi.mock('vue-router', () => ({ useRoute: () => ({ params: { collectionId: 'test' }, query: { q: 'JOIN' } }) }))
vi.mock('../api/content', () => ({
  searchCollection: async () => ({
    results: ['first', 'second'].map(buildId => ({ buildId, chunkId: 'same', title: buildId, snippet: 'JOIN' })),
  }),
  citation: vi.fn(),
}))

it('keeps the selected build when an earlier citation finishes last', async () => {
  let finish!: (value: { text: string }) => void
  vi.mocked(citation).mockReturnValueOnce(new Promise(resolve => { finish = resolve }))
    .mockResolvedValueOnce({ text: '最新选择' })
  const page = mount(SearchPage, { global: { stubs: { RouterLink: true } } })
  await flushPromises()
  const [first, second] = page.findAll('.result-card')
  await first!.trigger('click')
  await second!.trigger('click')
  await flushPromises()
  finish({ text: '过期结果' })
  await flushPromises()
  expect(page.get('.citation-text').text()).toBe('最新选择')
  expect(first!.attributes('aria-pressed')).toBe('false')
  expect(second!.attributes('aria-pressed')).toBe('true')
  page.unmount()
})
