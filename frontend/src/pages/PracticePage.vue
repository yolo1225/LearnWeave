<script setup lang="ts">
import Textarea from '../components/ui/Textarea.vue'
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ArrowRight, Play, Lightbulb } from 'lucide-vue-next'
import SampleBoundary from '../components/learning/SampleBoundary.vue'
import { useLearningStore } from '../stores/learning'
const learning = useLearningStore()
const route = useRoute()
const task = computed(() => learning.data?.tasks.find((item) => item.id === route.params.taskId))
const sql = computed({ get: () => learning.sqlDrafts[String(route.params.taskId)] ?? task.value?.starter ?? '', set: (value) => { learning.sqlDrafts[String(route.params.taskId)] = value } })
const busy = ref(false)
const result = ref('')
const error = ref('')
onMounted(() => learning.load())
async function run() {
  if (!task.value || busy.value) return
  busy.value = true; error.value = ''; result.value = ''
  try { result.value = (await learning.runSql(task.value.id, sql.value)).message }
  catch (cause) { error.value = cause instanceof Error ? cause.message : '样例交互失败。' }
  finally { busy.value = false }
}
</script>
<template>
  <section class="page-content practice-workspace">
    <SampleBoundary />
    <div class="page-heading"><div><p v-if="task" class="eyebrow">练习与实训</p><h1>{{ task?.title || '练习与实训' }}</h1><p v-if="!task">练习帮助发现问题；独立验证需要未见任务与实际执行证据。</p></div></div>
    <p v-if="learning.loading" role="status">正在读取样例…</p>
    <div v-else-if="learning.error" class="notice notice-error" role="alert">{{ learning.error }}<button class="text-button" @click="learning.load()">重试</button></div>
    <template v-else-if="!route.params.taskId"><nav class="section-links" aria-label="实训相关"><RouterLink to="/practice">SQL 练习</RouterLink><RouterLink to="/mistakes">错题记录</RouterLink><RouterLink to="/learning-evidence">学习证据</RouterLink></nav><div class="editorial-list"><article v-for="item in learning.data?.tasks" :key="item.id"><span class="sample-tag">SQL 练习样例</span><h2>{{ item.title }}</h2><p>{{ item.description }}</p><RouterLink :to="`/practice/sql/${item.id}`" class="text-link">开始练习<ArrowRight /></RouterLink></article></div><div class="feature-boundary"><p>诊断、错题训练与独立测验尚无可作答题集；不生成模拟成绩。</p></div></template>
    <div v-else-if="task" class="sql-layout">
      <aside class="sql-task"><RouterLink to="/practice" class="text-link">返回练习列表</RouterLink><h2>任务要求</h2><p>{{ task.description }}</p><h2>表结构 · 样例</h2><pre><code>{{ task.schema }}</code></pre><details @toggle="learning.hintsUsed[task.id] = learning.hintsUsed[task.id] || ($event.target as HTMLDetailsElement).open"><summary><Lightbulb />查看提示（会标记已使用提示）</summary><p>{{ task.hint }}</p></details><p v-if="learning.hintsUsed[task.id]" class="notice">本次样例已使用提示，不能作为独立验证。</p></aside>
      <div class="sql-editor"><form @submit.prevent="run"><label for="sql-draft">SQL 编辑器 <span>MySQL 8.0 · 样例</span></label><Textarea id="sql-draft" v-model="sql" class="code-input" rows="11" spellcheck="false" /><div class="form-actions"><span class="muted-copy">样例模式 · 未连接数据库</span><button class="primary-button" :disabled="busy || !sql.trim()"><Play />{{ busy ? '更新样例状态…' : '预览运行反馈' }}</button></div></form><section class="sql-result" aria-live="polite"><h2>运行结果</h2><p v-if="error" class="field-error" role="alert">{{ error }}</p><p v-else>{{ result || '尚未运行。样例不执行 SQL，不判分，不展示虚构结果表。' }}</p></section></div>
    </div>
    <div v-else class="empty-panel"><h2>找不到这个样例任务</h2><RouterLink to="/practice" class="secondary-button">返回练习列表</RouterLink></div>
  </section>
</template>
