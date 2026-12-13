<script setup lang="ts">
import { ref } from 'vue'
import { ArrowUpRight, FileText, Route, BookOpen, MessageSquare } from 'lucide-vue-next'
const selected = ref(0)
const scenes = [
  { label: '整理资料', icon: FileText, file: 'MySQL 学习笔记.pdf', heading: '让知识有迹可循', body: '归集资料 · 解析正文 · 定位原文', note: '功能示意 · 示例资料，不代表你的实际数据。' },
  { label: '持续对话', icon: MessageSquare, file: '为什么需要 LEFT JOIN？', heading: '让问题连接上下文', body: '带着问题，探索概念与例子之间的联系。', note: '样例 · 后端未接入' },
  { label: '学习路线', icon: Route, file: '我的目标 / 掌握 SQL 查询', heading: '把下一步看清楚', body: '基础查询 → 表间关联 → 综合实践', note: '样例 · 后端未接入' },
]
</script>
<template>
  <div class="weave-visual">
    <div class="visual-topline"><span><span class="tiny-dot" /> THE LEARNING CANVAS</span><span>产品概念演示</span></div>
    <div class="weave-stage">
      <svg class="weave-threads" viewBox="0 0 660 330" fill="none" aria-hidden="true">
        <g v-for="i in 14" :key="i">
          <path :d="`M 0 ${38 + i * 7} C 156 ${28 + i * 2} 120 305 330 172 S 490 ${320 - i * 9} 660 ${290 - i * 6}`" />
          <path :d="`M 0 ${245 + i * 5} C 165 ${304 - i * 8} 210 98 330 166 S 532 ${166 - i * 9} 660 ${30 + i * 6}`" />
        </g>
      </svg>
      <span class="canvas-note note-top">一页笔记，一点灵感。</span>
      <div class="floating-paper paper-back" aria-hidden="true"><FileText :size="20" /><span /><span /><span /></div>
      <div :key="selected" class="visual-card"><div class="visual-file"><component :is="scenes[selected]!.icon" :size="18" /><span>{{ scenes[selected]!.file }}</span><ArrowUpRight :size="16" /></div><div class="visual-card-body"><div class="visual-symbol"><BookOpen :size="28" :stroke-width="1.5" /></div><h3>{{ scenes[selected]!.heading }}</h3><p>{{ scenes[selected]!.body }}</p><div class="concept-nodes"><span>资料</span><i /><span>理解</span><i /><span>应用</span></div></div></div>
      <span class="canvas-note note-bottom">让每个知识点，都有所连接。</span>
      <span class="thread-node node-one" aria-hidden="true" /><span class="thread-node node-two" aria-hidden="true" />
    </div>
    <div class="visual-controls" role="group" aria-label="切换产品概念"><button v-for="(scene, index) in scenes" :key="scene.label" :aria-pressed="selected === index" @click="selected = index"><component :is="scene.icon" :size="16" />{{ scene.label }}</button></div>
    <p class="visual-caption" aria-live="polite">{{ scenes[selected]!.note }}</p>
  </div>
</template>
