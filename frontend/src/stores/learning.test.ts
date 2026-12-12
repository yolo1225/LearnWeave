import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useLearningStore } from './learning'

beforeEach(() => { setActivePinia(createPinia()) })

describe('learning preview isolation', () => {
  it('loads fresh fixtures without making a network request or persisting private content', async () => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch')
    const storageSpy = vi.spyOn(Storage.prototype, 'setItem')
    const store = useLearningStore()
    await store.load()
    store.data!.goals[0]!.title = 'changed in this session'
    const id = store.createConversation()
    store.conversations[0]!.draft = 'temporary draft'
    expect(id).toMatch(/^sample-/)
    store.clear()
    await store.load()
    expect(store.conversations).toEqual([])
    expect(store.data!.goals[0]!.title).not.toBe('changed in this session')
    expect(fetchSpy).not.toHaveBeenCalled()
    expect(storageSpy).not.toHaveBeenCalled()
    vi.restoreAllMocks()
  })

  it('never turns a mock SQL interaction into execution, a grade, or mastery evidence', async () => {
    const store = useLearningStore()
    await store.load()
    const task = store.data!.tasks[0]!
    await expect(store.runSql(task.id, 'SELECT 1')).resolves.toMatchObject({ status: 'not-executed' })
    await expect(store.runSql(task.id, '')).rejects.toThrow('请先输入 SQL')
    await expect(store.runSql('unknown-task', 'SELECT 1')).rejects.toThrow('样例任务不存在')
    expect(store.data!.goals[0]!.routeConfirmed).toBe(false)
  })

  it('respects cancellation and never claims an AI response was generated', async () => {
    const store = useLearningStore()
    const controller = new AbortController()
    controller.abort()
    await expect(store.reply('question', controller.signal)).rejects.toMatchObject({ name: 'AbortError' })
    await expect(store.reply('question', new AbortController().signal)).resolves.toContain('未调用 AI')
  })
})
