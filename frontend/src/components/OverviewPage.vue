<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { apiRequest } from '../api/client'
import { friendlyError } from '../stores/uploadQueue'

defineProps<{ displayName: string }>()
const collections = ref<{ collectionId: string; name: string }[]>([])
const collectionsLoading = ref(true)
const collectionsLoaded = ref(false)
const collectionsError = ref('')
async function loadCollections() {
  collectionsLoading.value = true
  collectionsError.value = ''
  try {
    collections.value = await apiRequest<{ collectionId: string; name: string }[]>('/collections')
    collectionsLoaded.value = true
  } catch (error) { collectionsError.value = friendlyError(error) }
  finally { collectionsLoading.value = false }
}
onMounted(loadCollections)
const today = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'full' }).format(new Date())

type Lesson = { id: number; title: string; detail: string; duration: string; kind: string; state: 'done' | 'current' | 'locked' }
const emit = defineEmits<{ navigate: [page: string]; notify: [message: string] }>()
const activeTab = ref('我的路线')
const selectedDomain = ref('MySQL 基础与 SQL 实践')
const showDomainMenu = ref(false)
const lessons = ref<Lesson[]>([
  { id: 1, title: '关系与表的基础概念', detail: '认识数据库、表、行与列', duration: '12 分钟', kind: '阅读', state: 'done' },
  { id: 2, title: 'SELECT 与表达式', detail: '从表中取出你需要的数据', duration: '18 分钟', kind: '学习 + 练习', state: 'current' },
  { id: 3, title: 'WHERE 条件筛选', detail: '用条件找到目标记录', duration: '20 分钟', kind: '学习 + 练习', state: 'locked' },
  { id: 4, title: '排序与分页', detail: '组织结果并控制返回范围', duration: '16 分钟', kind: '实操', state: 'locked' },
])
const completed = computed(() => lessons.value.filter((item) => item.state === 'done').length)
const progress = computed(() => Math.round((completed.value / lessons.value.length) * 100))
const currentLesson = computed(() => lessons.value.find((item) => item.state === 'current'))
function notify(message: string) { emit('notify', message) }
</script>

<template>
      <div class="content-wrap">
        <p role="note">学习界面样例：以下路线、进度和连续学习天数为演示数据；资料集合来自当前账号的真实接口。样例进度不代表你的学习记录。</p>
        <section class="welcome-row">
          <div><div class="eyebrow"><span class="eyebrow-line"></span>{{ today }}</div><h1>你好，{{ displayName }} <span class="wave">✳</span></h1><p class="welcome-subtitle">把注意力放在下一步，学习会慢慢变得清晰。</p></div>
          <div class="streak-card"><div class="streak-icon">✳</div><div><strong>样例连续学习 <b>3</b> 天</strong><span>今天再学一点点</span></div><div class="streak-days"><i class="on">一</i><i class="on">二</i><i class="on">三</i><i>四</i><i>五</i><i>六</i><i>日</i></div></div>
        </section>

        <section class="goal-banner" aria-label="当前学习目标">
          <div class="goal-main"><div class="goal-icon"><svg viewBox="0 0 24 24"><path d="M4 19.5V5.8A1.8 1.8 0 0 1 5.8 4H20v15H5.8A1.8 1.8 0 0 1 4 17.2M8 8h8M8 11.5h6"/></svg></div><div class="goal-copy"><div class="goal-label">样例学习目标 <span class="goal-status"><i></i>进行中</span></div><div class="goal-title-row"><h2>{{ selectedDomain }}</h2><button class="switch-button" @click="showDomainMenu = !showDomainMenu" :aria-expanded="showDomainMenu">切换目标<svg viewBox="0 0 16 16"><path d="m4 6 4 4 4-4"/></svg></button><div v-if="showDomainMenu" class="goal-menu"><button @click="selectedDomain = 'MySQL 基础与 SQL 实践'; showDomainMenu = false">MySQL 基础与 SQL 实践 <span>当前</span></button><button @click="selectedDomain = '新增学习目标'; showDomainMenu = false; notify('请从目标创建流程补充学习范围')">＋ 创建新目标</button></div></div><p>从零开始，建立查询、筛选与分析数据的能力</p></div></div>
          <div class="goal-progress"><div class="progress-heading"><span>样例路线进度</span><strong>{{ progress }}<small>%</small></strong></div><div class="progress-track"><i :style="{ width: `${progress}%` }"></i></div><span class="progress-caption">{{ completed }} / {{ lessons.length }} 个学习节点完成</span></div>
          <div class="goal-divider"></div><div class="goal-date"><span>预计学习节奏</span><strong>每周 4 次</strong><small>按自己的节奏前进</small></div>
        </section>

        <div class="section-heading"><div><h2>接下来做什么</h2><p>为你整理好的下一步，从这里继续就好。</p></div><button class="text-button" @click="emit('navigate', '我的路线')">查看完整路线 <span>↗</span></button></div>

        <section class="dashboard-grid">
          <article class="next-card">
            <div class="next-card-top"><span class="next-kicker"><i></i>你的下一步</span><button class="dots" aria-label="任务选项" @click="notify('任务选项')">···</button></div>
            <div class="lesson-number">节点 {{ String(currentLesson?.id ?? 2).padStart(2, '0') }} <span>·</span> 基础查询</div>
            <h3>{{ currentLesson?.title ?? '路线已完成' }}</h3><p class="lesson-description">{{ currentLesson?.detail ?? '你已完成当前路线的所有节点。' }}。理解查询如何从数据表中取出有用的信息。</p>
            <div class="lesson-tags"><span><svg viewBox="0 0 16 16"><circle cx="8" cy="8" r="5.5"/><path d="M8 5v3.5l2.2 1.3"/></svg>约 {{ currentLesson?.duration ?? '18 分钟' }}</span><span><svg viewBox="0 0 16 16"><path d="M3 3.5h10v9H3zM5.5 6h5M5.5 8.5h5M5.5 11h2.5"/></svg>{{ currentLesson?.kind ?? '学习' }}</span></div>
            <div class="next-card-bottom"><div class="source-avatars"><span class="source-book">▤</span><span>基于你的学习路线</span><button class="source-info" aria-label="来源信息" @click="notify('内容将结合已选资料与学习目标生成')">i</button></div><button class="primary-button" @click="emit('navigate', '学习工作区')">继续学习 <span>→</span></button></div>
          </article>

          <article class="route-card">
            <div class="card-title-row"><div><h3>我的路线</h3><p>按顺序搭建 SQL 基础</p></div><button class="subtle-button" @click="activeTab = activeTab === '我的路线' ? '学习概览' : '我的路线'">{{ activeTab === '我的路线' ? '路线概览' : '返回路线' }}</button></div>
            <div class="route-list"><div v-for="lesson in lessons" :key="lesson.id" class="route-item" :class="`state-${lesson.state}`">
              <div class="route-marker"><span v-if="lesson.state === 'done'">✓</span><span v-else>{{ lesson.id }}</span></div><div class="route-line"></div><div class="route-content"><div class="route-text"><strong>{{ lesson.title }}</strong><span>{{ lesson.detail }}</span></div><div class="route-meta"><span>{{ lesson.duration }}</span><span v-if="lesson.state === 'done'" class="done-label">已完成</span><span v-else-if="lesson.state === 'current'" class="current-label">正在学习</span><svg v-else viewBox="0 0 16 16"><rect x="3.5" y="7" width="9" height="7" rx="1.5"/><path d="M5.5 7V5a2.5 2.5 0 0 1 5 0v2"/></svg></div></div>
            </div></div>
            <button class="route-footer" @click="notify('路线可以按你的目标与基础继续调整')">查看路线安排 <span>→</span></button>
          </article>

          <article class="evidence-card">
            <div class="card-title-row"><div><h3>学习证据</h3><p>记录你的真实进展</p></div><button class="more-round" aria-label="更多学习证据" @click="notify('学习报告正在准备中')">···</button></div>
            <div class="evidence-empty"><div class="evidence-illustration"><div class="illustration-paper"><i></i><i></i><i></i><b>✓</b></div><span class="sparkle s1">✳</span><span class="sparkle s2">✦</span><span class="illustration-dot"></span></div><strong>你的学习记录正在开始</strong><p>完成练习与独立验证后，<br>这里会呈现不同类型的学习证据。</p><button @click="notify('学习报告会区分练习、自述与独立验证')">了解学习证据 <span>→</span></button></div>
            <div class="evidence-footnote"><span class="info-badge">i</span>阅读完成不等于掌握，证据会如实记录。</div>
          </article>
        </section>

        <section class="bottom-grid"><article class="materials-card"><div class="bottom-card-heading"><div><span class="small-label">当前账号的真实资料</span><h3>我的资料集合</h3></div><button class="small-link" @click="emit('navigate', '资料库')">管理资料 <span>↗</span></button></div>
          <p v-if="collectionsLoading" role="status">正在加载资料集合…</p>
          <div v-else-if="collectionsError" role="alert"><p>{{ collectionsError }}</p><button class="outline-button" @click="loadCollections">重试加载</button></div>
          <template v-else-if="collectionsLoaded">
            <p v-if="!collections.length">你还没有资料集合。前往资料库创建集合并导入文件。</p>
            <template v-else><p>{{ collections.length }} 个资料集合</p><ul><li v-for="collection in collections" :key="collection.collectionId">{{ collection.name }}</li></ul></template>
          </template>
          <div class="materials-note">集合不代表资料已处理或可检索；具体状态请在资料库查看。</div></article>
          <article class="quick-card"><div><span class="small-label">随时开始</span><h3>想学点别的？</h3><p>选一个问题、主题或资料，开启新的学习。</p><button class="outline-button" @click="notify('新学习入口正在准备中')"><span>＋</span> 开始新的学习</button></div><div class="quick-art"><span class="art-orbit orbit-one"></span><span class="art-orbit orbit-two"></span><div class="art-book"><i></i><b></b></div><span class="art-star">✳</span></div></article></section>
        <footer class="page-footer"><span>给自己一点时间，进步会悄悄发生。</span><span>Learning is a journey, not a race. <b>✳</b></span></footer>
      </div>
</template>
