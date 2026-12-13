import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { reactive } from 'vue'
import { useLearningStore } from '../stores/learning'
import LearnPage from './LearnPage.vue'

const route = reactive({ fullPath: '/conversations/test', params: { conversationId: 'test' } })
vi.mock('vue-router', () => ({ useRoute: () => route, useRouter: () => ({ push: vi.fn() }) }))
let wrapper: ReturnType<typeof mount> | undefined
beforeEach(() => {
  route.fullPath = '/conversations/test'; route.params.conversationId = 'test'
  setActivePinia(createPinia())
  useLearningStore().conversations.push({ id: 'test', title: '测试会话', messages: [], draft: '' })
  Element.prototype.scrollIntoView = vi.fn()
})
afterEach(() => { wrapper?.unmount(); vi.restoreAllMocks() })
function render() {
  wrapper = mount(LearnPage, { global: { stubs: { RouterLink: { template: '<a><slot /></a>' }, SidePanel: { template: '<div><slot name="trigger" /></div>' } } } })
  return wrapper
}

describe('learning composer behavior', () => {
  it('does not submit IME composition or Shift+Enter and submits ordinary Enter once', async () => {
    const page = render()
    await flushPromises()
    const input = page.get('textarea')
    await input.setValue('如何理解 LEFT JOIN？')
    await input.trigger('keydown', { key: 'Enter', isComposing: true })
    await input.trigger('keydown', { key: 'Enter', shiftKey: true })
    expect(useLearningStore().conversations[0]!.messages).toHaveLength(0)
    await input.trigger('keydown', { key: 'Enter' })
    await flushPromises()
    expect(useLearningStore().conversations[0]!.messages.map((item) => item.role)).toEqual(['user', 'assistant'])
    expect(page.text()).toContain('样例 · 后端未接入')
    expect(page.text()).toContain('未调用 AI')
  })

  it('preserves a conversation draft across component unmount and remount', async () => {
    const page = render()
    await page.get('textarea').setValue('未发送的问题')
    page.unmount()
    const again = render()
    expect((again.get('textarea').element as HTMLTextAreaElement).value).toBe('未发送的问题')
  })

  it('keeps the submitted question when the adapter fails, without fabricating a reply', async () => {
    const store = useLearningStore()
    vi.spyOn(store, 'reply').mockRejectedValue(new Error('样例读取失败'))
    const page = render()
    await page.get('textarea').setValue('保留这个问题')
    await page.get('form').trigger('submit')
    await flushPromises()
    expect(store.conversations[0]!.messages).toHaveLength(1)
    expect(page.text()).toContain('保留这个问题')
    expect(page.text()).toContain('样例读取失败')
    expect((page.get('textarea').element as HTMLTextAreaElement).value).toBe('保留这个问题')
    vi.mocked(store.reply).mockResolvedValue('重试样例回复，未调用 AI')
    await page.get('button.text-button').trigger('click')
    await flushPromises()
    expect(store.conversations[0]!.messages.map((item) => item.role)).toEqual(['user', 'assistant'])
  })

  it('keeps the reading position until the user jumps to the latest reply', async () => {
    const page = render()
    await flushPromises()
    useLearningStore().conversations[0]!.messages.push({ id: '1', role: 'user', text: '问题' })
    const feed = page.get('.conversation-body')
    Object.defineProperty(feed.element, 'scrollHeight', { value: 900 })
    await feed.trigger('scroll')
    expect(page.text()).toContain('回到底部')
    await page.get('.jump-latest').trigger('click')
    expect(feed.element.scrollTop).toBe(900)
    expect(page.text()).not.toContain('回到底部')
  })

  it('appends a prompt without overwriting the draft or sending it', async () => {
    const page = render()
    await page.get('textarea').setValue('我的问题')
    await page.get('.prompt-tools button').trigger('click')
    expect((page.get('textarea').element as HTMLTextAreaElement).value).toBe('我的问题\n请用一个简单的例子解释：')
    expect(useLearningStore().conversations[0]!.messages).toHaveLength(0)
  })

  it('retains an unsent new-conversation draft when opening another workspace', async () => {
    route.fullPath = '/learn'; route.params.conversationId = ''
    const page = render()
    await page.get('textarea').setValue('从新对话开始的草稿')
    page.unmount()
    expect((render().get('textarea').element as HTMLTextAreaElement).value).toBe('从新对话开始的草稿')
  })
})
