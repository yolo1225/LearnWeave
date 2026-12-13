<script setup lang="ts">
import Textarea from '../components/ui/Textarea.vue'
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Sparkles, CodeXml, Lightbulb, ArrowDown, Send, Square, PanelLeft, PanelRight, ArrowRight, BookOpen } from 'lucide-vue-next'
import ConversationList from '../components/learning/ConversationList.vue'
import LearningContext from '../components/learning/LearningContext.vue'
import SidePanel from '../components/ui/SidePanel.vue'
import { useLearningStore } from '../stores/learning'
import type { Conversation } from '../domain/learning'

const prompts = [
  { label: '解释概念', icon: Lightbulb, text: '请用一个简单的例子解释：' },
  { label: '比较写法', icon: CodeXml, text: '请比较下面两种 SQL 写法的区别：' },
  { label: '生成练习', icon: Sparkles, text: '请围绕这个知识点出一道练习题：' },
]
const learning = useLearningStore()
const route = useRoute()
const router = useRouter()
const incoming = ref(new Set<string>())
function appendMessage(conversation: Conversation, role: 'user' | 'assistant', text: string) {
  const id = crypto.randomUUID()
  if (!window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) incoming.value.add(id)
  conversation.messages.push({ id, role, text })
}

const busy = ref(false)
const error = ref('')
const failed = ref(false)
const sessionOpen = ref(false)
const contextOpen = ref(false)
const hideSessions = ref(false)
const hideContext = ref(false)
function collapse(side: 'session' | 'context') {
  document.querySelector<HTMLButtonElement>('.desktop-' + side + '-toggle')?.focus()
  if (side === 'session') hideSessions.value = true
  else hideContext.value = true
}
const feed = ref<HTMLElement>()
const away = ref(false)
const composer = ref<HTMLElement>()

// Measure the label, not the button's minimum touch height.
watch(composer, (form, _, onCleanup) => {
  if (!form || typeof ResizeObserver === 'undefined') return
  const observer = new ResizeObserver(entries => {
    for (const { target, contentRect } of entries) {
      const lineHeight = parseFloat(getComputedStyle(target).lineHeight)
      target.parentElement?.classList.toggle('is-multiline', contentRect.height > lineHeight * 1.5)
    }
  })
  form.querySelectorAll('.prompt-tools button > span').forEach(label => observer.observe(label))
  onCleanup(() => observer.disconnect())
})

// Commit the grid once. Ease the content from its current visual position,
// including when a second toggle interrupts the first one.
const shifts = new WeakMap<HTMLElement, Animation>()
watch([hideSessions, hideContext], async () => {
  const followLatest = !away.value && !!current.value?.messages.length
  const elements = [feed.value, composer.value].filter((el): el is HTMLElement => !!el)
  const previous = elements.map(el => el.getBoundingClientRect().left)
  await nextTick()
  if (followLatest) toLatest()
  const reduce = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches
  elements.forEach(el => shifts.get(el)?.cancel())
  if (reduce) return
  const offsets = elements.map((el, i) => previous[i]! - el.getBoundingClientRect().left)
  elements.forEach((el, i) => {
    if (!offsets[i] || !el.animate) return
    const style = getComputedStyle(el)
    shifts.set(el, el.animate(
      [{ translate: offsets[i] + 'px' }, { translate: '0px' }],
      { duration: parseFloat(style.getPropertyValue('--panel-duration')), easing: style.getPropertyValue('--ease-enter').trim() },
    ))
  })
})

function trackReadingPosition() {
  const el = feed.value
  if (el) away.value = !!current.value?.messages.length && el.scrollHeight - el.scrollTop - el.clientHeight > 48
}

function toLatest() {
  if (feed.value) feed.value.scrollTop = current.value?.messages.length ? feed.value.scrollHeight : 0
  away.value = false
}
let controller: AbortController | undefined
const current = computed(() => learning.conversations.find((item) => item.id === route.params.conversationId))
const missing = computed(() => !!route.params.conversationId && !current.value)
const draft = computed({ get: () => current.value?.draft ?? learning.startDraft, set: (value) => { if (current.value) current.value.draft = value; else learning.startDraft = value } })

async function insertPrompt(text: string) {
  draft.value = draft.value ? draft.value + '\n' + text : text
  await nextTick()
  const input = document.querySelector<HTMLTextAreaElement>('#learning-input')
  input?.focus()
  input?.setSelectionRange(input.value.length, input.value.length)
}

async function send() {
  if (!draft.value.trim() || busy.value || missing.value) return
  const text = draft.value.trim()
  if (failed.value && current.value?.messages.at(-1)?.text === text) return retry()
  if (!current.value) {
    const id = learning.createConversation()
    await router.push(`/conversations/${id}`)
    if (route.params.conversationId !== id) return
    learning.startDraft = ''
  }
  const conversation = current.value
  if (!conversation) return
  appendMessage(conversation, 'user', text)
  if (conversation.messages.length === 1) conversation.title = text
  conversation.draft = ''
  void nextTick(toLatest)
  await respond(conversation, text)
}

async function respond(conversation: Conversation, text: string) {
  error.value = ''; failed.value = false; busy.value = true
  const operation = new AbortController()
  controller = operation
  try {
    const reply = await learning.reply(text, operation.signal)
    if (!operation.signal.aborted) appendMessage(conversation, 'assistant', reply)
  } catch (cause) {
    if (!operation.signal.aborted) {
      if (!conversation.draft) conversation.draft = text
      error.value = cause instanceof Error ? cause.message : '样例回复失败，请重试。'; failed.value = true }
  } finally {
    if (controller === operation) busy.value = false
    if (!operation.signal.aborted) { await nextTick(); if (!away.value) toLatest() }
  }
}
async function retry() {
  const conversation = current.value
  const last = conversation?.messages.at(-1)
  if (conversation && last?.role === 'user' && !busy.value) {
    if (conversation.draft === last.text) conversation.draft = ''
    await respond(conversation, last.text)
  }
}
function keydown(event: KeyboardEvent) {
  if (event.key === 'Enter' && !event.shiftKey && !event.isComposing && event.keyCode !== 229) { event.preventDefault(); void send() }
}
function stop() { controller?.abort(); busy.value = false; failed.value = false; error.value = '样例回复已停止，已有消息仍在本次会话中。' }
watch(() => route.fullPath, () => { incoming.value.clear(); controller?.abort(); void nextTick(toLatest); busy.value = false; error.value = ''; failed.value = false; sessionOpen.value = false; contextOpen.value = false })
watch(sessionOpen, (value) => { if (value) contextOpen.value = false })
watch(contextOpen, (value) => { if (value) sessionOpen.value = false })
onMounted(async () => { await learning.load(); await nextTick(); toLatest() })
onUnmounted(() => controller?.abort())
</script>
<template>
  <div class="learning-workspace" :class="{ 'sessions-hidden': hideSessions, 'context-hidden': hideContext }">
    <aside id="learning-sessions" class="session-column" :inert="hideSessions" aria-label="学习会话"><div class="column-heading"><strong>学习空间</strong><button class="icon-control" aria-label="收起会话栏" @click="collapse('session')"><PanelLeft /></button></div><ConversationList /></aside>
    <section class="conversation-column">
      <div class="conversation-toolbar">
        <button class="icon-control desktop-session-toggle" aria-controls="learning-sessions" :aria-expanded="!hideSessions" aria-label="切换会话栏" @click="hideSessions = !hideSessions"><PanelLeft /></button>
        <SidePanel v-model:open="sessionOpen" title="学习会话" description="样例会话仅保留在本次内存会话。"><template #trigger><button class="icon-control drawer-session-toggle" aria-label="打开会话列表"><PanelLeft /></button></template><ConversationList /></SidePanel>
        <div class="chat-title">
          <strong>{{ current?.title || '学习对话' }}</strong>
          <span class="sample-tag">样例 · 后端未接入</span>
        </div>
        <button class="icon-control desktop-context-toggle" aria-controls="learning-inspector" :aria-expanded="!hideContext" aria-label="切换学习上下文" @click="hideContext = !hideContext"><PanelRight /></button>
        <SidePanel v-model:open="contextOpen" side="right" title="学习上下文" description="当前目标、路线与证据的设计样例。"><template #trigger><button class="icon-control drawer-context-toggle" aria-label="打开学习上下文"><PanelRight /></button></template><LearningContext /></SidePanel>
      </div>
      <div ref="feed" class="conversation-body" @scroll="trackReadingPosition">
        <div v-if="learning.error" class="notice notice-error" role="alert">{{ learning.error }}<button class="text-button" @click="learning.load()">重试</button></div>
        <p v-if="learning.loading" role="status">正在读取样例…</p>
        <div v-if="missing" class="empty-panel"><h1>此样例会话已失效</h1><p>刷新或更换账号会清除样例历史。可以开始新对话。</p><RouterLink to="/learn" class="primary-button">开始新对话</RouterLink></div>
        <template v-else>
          <div v-if="!current?.messages.length" class="learning-welcome">
            <p class="eyebrow"><span class="weave-mark" aria-hidden="true"><i /><i /><i /></span> LearnWeave</p><h1>今天想弄懂什么？</h1><p>写下问题，或从下面的阅读样例开始。</p>
            <div class="welcome-resources"><RouterLink v-for="resource in learning.data?.resources" :key="resource.id" :to="`/resources/${resource.id}`"><BookOpen /><span><strong>{{ resource.title }}</strong><small>{{ resource.summary }}</small></span><ArrowRight /></RouterLink></div>
          </div>
          <div class="message-flow" role="log" aria-label="样例对话消息">
            <article v-for="message in current?.messages" :key="message.id" class="learning-message" :class="[message.role, { incoming: incoming.has(message.id) }]" @animationend.self="incoming.delete(message.id)"><span class="message-role">{{ message.role === 'user' ? '你' : 'LearnWeave · 样例回复' }}</span><p>{{ message.text }}</p></article>
          </div>
          <p v-if="busy" role="status" class="muted-copy">正在生成样例回复…</p>
        </template>
      </div>
      <form v-if="!missing" ref="composer" class="composer-area" @submit.prevent="send">
        <button v-if="away" class="secondary-button jump-latest" type="button" @click="toLatest"><ArrowDown />回到底部</button>
        <p v-if="error" class="field-error" role="status">{{ error }}<button v-if="failed" type="button" class="text-button" @click="retry">重试样例回复</button></p>
        <div class="prompt-tools" role="group" aria-label="插入提问模板">
          <button v-for="prompt in prompts" :key="prompt.label" type="button" @click="insertPrompt(prompt.text)">
            <component :is="prompt.icon" /><span>{{ prompt.label }}</span>
          </button>
        </div>
        <label class="sr-only" for="learning-input">输入学习问题</label>
        <div class="composer"><Textarea id="learning-input" v-model="draft" rows="2" placeholder="描述你的目标，或问一个具体问题…" @keydown="keydown" /><div class="composer-actions"><span>未调用 AI · 刷新清空</span><button v-if="busy" type="button" class="primary-button" @click="stop"><Square />停止</button><button v-else class="primary-button" :disabled="!draft.trim()"><Send />发送</button></div></div>
        <p class="composer-help"><span>Enter 发送 · Shift + Enter 换行</span>请勿输入私人资料。</p>
      </form>
    </section>
    <aside id="learning-inspector" class="context-column" :inert="hideContext" aria-label="学习上下文"><div class="column-heading"><strong>学习上下文</strong><button class="icon-control" aria-label="收起学习上下文" @click="collapse('context')"><PanelRight /></button></div><LearningContext /></aside>
  </div>
</template>
