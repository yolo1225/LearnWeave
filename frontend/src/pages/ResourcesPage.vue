<script setup lang="ts">
import Input from '../components/ui/Input.vue'
import Textarea from '../components/ui/Textarea.vue'
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { BookOpen, ArrowLeft, ArrowRight } from 'lucide-vue-next'
import { useLearningStore } from '../stores/learning'
import SampleBoundary from '../components/learning/SampleBoundary.vue'
const learning = useLearningStore()
const route = useRoute()
const enlarged = ref(false)
const startedOnly = ref(false)
const query = ref('')
const resource = computed(() => learning.data?.resources.find((item) => item.id === route.params.resourceId))
const resources = computed(() => learning.data?.resources.filter((item) => (!startedOnly.value || learning.positions[item.id] !== undefined) && `${item.title} ${item.summary}`.toLowerCase().includes(query.value.toLowerCase())) ?? [])
const studying = computed(() => route.path.startsWith('/study/'))
const note = computed({ get: () => learning.notes[String(route.params.resourceId)] || '', set: (value) => { learning.notes[String(route.params.resourceId)] = value } })
const position = computed({ get: () => learning.positions[String(route.params.resourceId)] ?? 0, set: (value) => { learning.positions[String(route.params.resourceId)] = value } })
onMounted(() => learning.load())
</script>
<template>
  <section class="page-content resources-page" :class="{ 'reading-workspace': studying }">
    <SampleBoundary />
    <div v-if="route.params.resourceId" class="breadcrumb-row"><RouterLink :to="studying ? `/resources/${route.params.resourceId}` : '/resources'"><ArrowLeft />{{ studying ? '返回资源详情' : '学习资源' }}</RouterLink></div>
    <p v-if="learning.loading" role="status">正在读取样例资源…</p>
    <div v-else-if="learning.error" class="notice notice-error" role="alert">{{ learning.error }}<button class="text-button" @click="learning.load()">重试</button></div>
    <template v-else-if="!route.params.resourceId">
      <div class="page-heading"><div><p class="eyebrow">为当前问题找到材料</p><h1>学习资源</h1><p>个性化学习资源与原始资料分别管理。</p></div></div>
      <div class="resource-tools"><label class="search-label" for="resource-query">查找样例资源<Input id="resource-query" v-model="query" type="search" placeholder="按标题或内容简介查找" /></label><button class="secondary-button" :aria-pressed="startedOnly" @click="startedOnly = !startedOnly">只看有阅读位置的资源</button></div>
      <div class="editorial-list"><article v-for="item in resources" :key="item.id"><BookOpen /><span class="chapter-count">{{ item.sections.length }} 节</span><h2>{{ item.title }}</h2><p>{{ item.summary }}</p><p class="muted-copy">{{ item.quality }}</p><RouterLink :to="`/resources/${item.id}`" class="text-link">打开资源<ArrowRight /></RouterLink></article></div>
      <div v-if="!resources.length" class="empty-panel"><h2>没有匹配的样例资源</h2><button class="secondary-button" @click="query = ''; startedOnly = false">清除筛选</button></div>
    </template>
    <template v-else-if="resource">
      <div class="page-heading"><div><p class="eyebrow">{{ studying ? '专注学习' : '资源详情 · 展示版本' }}</p><h1>{{ resource.title }}</h1><p>{{ resource.summary }}</p></div><RouterLink v-if="!studying" :to="`/study/${resource.id}`" class="primary-button">{{ learning.positions[resource.id] === undefined ? '开始阅读' : '继续阅读' }}<ArrowRight /></RouterLink></div>
      <p class="muted-copy">{{ resource.quality }}。未绑定真实来源，不能作为可信引用或正式教材。</p>
      <div v-if="studying" class="study-layout">
        <article class="reading-prose" :class="{ enlarged }"><nav aria-label="章节选择" class="chapter-navigation"><button class="secondary-button" :aria-pressed="enlarged" @click="enlarged = !enlarged">{{ enlarged ? '标准字号' : '大号阅读' }}</button><button v-for="(section, index) in resource.sections" :key="section.title" class="secondary-button" :aria-current="position === index ? 'step' : undefined" @click="position = index">{{ index + 1 }}. {{ section.title }}</button></nav><template v-for="(section, index) in resource.sections" :key="section.title"><section v-if="position === index"><p class="eyebrow">第 {{ index + 1 }} 节 / 共 {{ resource.sections.length }} 节</p><h2>{{ section.title }}</h2><p>{{ section.body }}</p><pre v-if="section.code"><code>{{ section.code }}</code></pre></section></template><div class="reading-actions"><button class="secondary-button" :disabled="position === 0" @click="position--">上一节</button><button v-if="position < resource.sections.length - 1" class="primary-button" @click="position++; learning.notify()">继续阅读</button><RouterLink v-else to="/practice" class="primary-button">进入练习<ArrowRight /></RouterLink></div><p class="muted-copy">阅读位置仅在本次样例会话中保留。阅读不产生掌握结论。</p></article>
        <aside class="study-notes"><label for="study-note">临时笔记</label><Textarea id="study-note" v-model="note" rows="8" placeholder="记下问题，返回时继续（刷新后清除）" /><p class="muted-copy">仅保留在内存，未保存到服务端。</p><RouterLink to="/learn" class="text-link">回到学习对话</RouterLink></aside>
      </div>
      <div v-else class="resource-outline"><section><h2>内容目录</h2><ol><li v-for="(section, index) in resource.sections" :key="section.title"><RouterLink :to="`/study/${resource.id}`" @click="position = index">{{ index + 1 }}. {{ section.title }}<ArrowRight /></RouterLink></li></ol></section><section><h2>依据与质量</h2><p>当前为集中维护的界面展示样例，无生成任务、真实来源版本或独立评测记录。阅读不计入掌握证据。</p></section></div>
    </template>
    <div v-else class="empty-panel"><h2>样例资源不存在</h2><RouterLink to="/resources" class="secondary-button">返回资源列表</RouterLink></div>
  </section>
</template>
