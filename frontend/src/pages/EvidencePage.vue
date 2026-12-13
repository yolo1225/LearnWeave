<script setup lang="ts">
import { computed, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { ArrowRight, FileQuestion } from 'lucide-vue-next'
import SampleBoundary from '../components/learning/SampleBoundary.vue'
import { useLearningStore } from '../stores/learning'
const route = useRoute()
const learning = useLearningStore()
const memory = computed(() => route.path === '/learning-memory')
onMounted(() => learning.load())
</script>
<template>
  <section class="page-content evidence-page">
    <SampleBoundary />
    <div class="page-heading"><div><p class="eyebrow">{{ memory ? '学习上下文' : '依据先于结论' }}</p><h1>{{ memory ? '学习记忆' : '学习证据' }}</h1><p>{{ memory ? '显式目标与阅读位置分别展示，不声称 AI 已记住。' : '自述、阅读、练习与独立验证保留各自含义。' }}</p></div></div>
    <nav class="section-links" aria-label="学情视图">
      <RouterLink to="/learning-evidence">证据概览</RouterLink>
      <RouterLink to="/learning-memory">学习记忆</RouterLink>
    </nav>
    <p v-if="learning.loading" role="status">正在读取样例…</p>
    <div v-else-if="learning.error" class="notice notice-error" role="alert">{{ learning.error }}<button class="text-button" @click="learning.load()">重试</button></div>
    <div v-else-if="memory" class="editorial-list"><article v-for="goal in learning.data?.goals" :key="goal.id"><span class="sample-tag">显式样例目标 · 当前内存会话</span><h2>{{ goal.title }}</h2><p>{{ goal.background }}</p><RouterLink :to="`/routes/${goal.id}`" class="text-link">打开关联路线<ArrowRight /></RouterLink></article><article><h2>阅读位置</h2><p v-if="!Object.keys(learning.positions).length">尚无样例阅读位置。</p><p v-for="(position, id) in learning.positions" :key="id"><RouterLink :to="`/study/${id}`">{{ learning.data?.resources.find((resource) => resource.id === id)?.title }} · 第 {{ position + 1 }} 节</RouterLink></p></article></div>
    <template v-else><section class="evidence-intro"><FileQuestion /><div><h2>掌握情况：未知</h2><p>暂无实际作答、隔离 SQL 执行或未见题独立验证。样例交互不计入能力证据。</p><RouterLink to="/practice" class="text-link">进入练习样例<ArrowRight /></RouterLink></div></section><div class="evidence-types"><article><h2>自述与阅读</h2><p>描述基础与阅读经历，用于理解上下文。</p><span class="sample-tag">不能证明独立完成</span></article><article><h2>练习与提示</h2><p>保留错误与辅助情况，帮助制定巩固方向。</p><span class="sample-tag">无真实作答记录</span></article><article><h2>独立验证与产物</h2><p>需真实执行结果、版本、范围和原始记录。</p><span class="sample-tag">尚未验证</span></article></div></template>
  </section>
</template>
