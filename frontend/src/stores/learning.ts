import { defineStore } from 'pinia'
import { mockLearningAdapter } from '../mocks/learning'
import type { Conversation, LearningSnapshot } from '../domain/learning'

// Only this boundary knows the mock provider. Never use it as a real request fallback.
const adapter = mockLearningAdapter
export const useLearningStore = defineStore('learning-preview', {
  state: () => ({
    mode: adapter.mode,
    data: null as LearningSnapshot | null,
    loading: false, error: '', feedback: '', startDraft: '',
    conversations: [] as Conversation[],
    notes: {} as Record<string, string>,
    positions: {} as Record<string, number>,
    sqlDrafts: {} as Record<string, string>,
    hintsUsed: {} as Record<string, boolean>,
  }),
  actions: {
    async load() {
      if (this.data || this.loading) return
      this.loading = true; this.error = ''
      try { this.data = await adapter.load() }
      catch (error) { this.error = error instanceof Error ? error.message : '样例无法读取。' }
      finally { this.loading = false }
    },
    createConversation() {
      const conversation: Conversation = { id: `sample-${crypto.randomUUID()}`, title: '新对话', messages: [], draft: '' }
      this.conversations.unshift(conversation)
      return conversation.id
    },
    async reply(text: string, signal: AbortSignal) { return adapter.reply(text, signal) },
    addGoal(title: string, scope: string, background: string) {
      if (!this.data || !title.trim()) return
      const id = `sample-${crypto.randomUUID()}`
      this.data.goals.unshift({ id, title: title.trim(), scope: scope.trim(), background: background.trim() || '基础未知', routeConfirmed: false })
      this.notify()
      return id
    },
    notify() { this.feedback = '样例状态已更新，未写入业务服务；刷新页面后重置。' },
    async runSql(taskId: string, sql: string) { return adapter.runSql(taskId, sql) },
    clear() { this.$reset() },
  },
})
