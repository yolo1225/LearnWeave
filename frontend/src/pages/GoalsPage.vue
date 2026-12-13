<script setup lang="ts">
import FormField from '../components/ui/FormField.vue'
import Input from '../components/ui/Input.vue'
import Textarea from '../components/ui/Textarea.vue'
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Plus, ArrowRight, Check, Route } from 'lucide-vue-next'
import SampleBoundary from '../components/learning/SampleBoundary.vue'
import { useLearningStore } from '../stores/learning'
const learning = useLearningStore()
const route = useRoute()
const router = useRouter()
const title = ref('')
const scope = ref('')
const background = ref('')
const form = computed(() => route.path === '/goals/new' || route.path.endsWith('/edit'))
const selected = computed(() => learning.data?.goals.find((goal) => goal.id === (route.params.goalId || route.params.routeId)))
const routeView = computed(() => !!route.params.routeId)
onMounted(() => learning.load())
watch(() => [route.fullPath, selected.value?.id], () => {
  title.value = selected.value?.title || ''; scope.value = selected.value?.scope || ''; background.value = selected.value?.background || ''
}, { immediate: true })
async function save() {
  if (!title.value.trim()) return
  if (selected.value) {
    selected.value.title = title.value.trim(); selected.value.scope = scope.value; selected.value.background = background.value
    selected.value.routeConfirmed = false; learning.notify()
    await router.push(`/routes/${selected.value.id}`)
  } else {
    const id = learning.addGoal(title.value, scope.value, background.value)
    if (id) await router.push(`/routes/${id}`)
  }
}
</script>
<template>
  <section class="page-content goals-page">
    <SampleBoundary />
    <div class="page-heading"><div><p class="eyebrow">目标与路线</p><h1>{{ form ? '把目标说清楚' : routeView ? selected?.title || '路线不可用' : '我的学习目标' }}</h1><p>路线组织学习顺序；阅读进度与掌握证据分别记录。</p></div><RouterLink v-if="!form && !routeView" to="/goals/new" class="primary-button"><Plus />建立目标</RouterLink></div>
    <p v-if="learning.feedback" class="notice" role="status">{{ learning.feedback }}</p>
    <p v-if="learning.loading" role="status">正在读取样例…</p>
    <div v-else-if="learning.error" class="notice notice-error" role="alert">{{ learning.error }}<button class="text-button" @click="learning.load()">重试</button></div>
    <form v-else-if="form && (!route.params.goalId || selected)" class="editor-form" @submit.prevent="save">
      <FormField id="goal-title" v-slot="{ control }" label="学习目标"><Input v-bind="control" v-model="title" required placeholder="你希望能独立完成什么？" /></FormField>
      <FormField id="goal-scope" v-slot="{ control }" label="学习范围"><Textarea v-bind="control" v-model="scope" rows="3" placeholder="关注的主题、资料范围或具体问题" /></FormField>
      <FormField id="goal-background" v-slot="{ control }" label="当前基础（可选）"><Textarea v-bind="control" v-model="background" rows="2" placeholder="可以留空，不影响先阅读" /></FormField>
      <p class="muted-copy">当前未接入资料选择与路线生成。提交仅更新样例目标，下面的路线为固定教学展示样例，不能视为个性化生成结果。修改后需重新确认。</p>
      <div class="form-actions"><RouterLink to="/goals" class="secondary-button">取消</RouterLink><button class="primary-button" :disabled="!title.trim()">确认样例目标</button></div>
    </form>
    <div v-else-if="routeView && selected" class="route-workspace">
      <aside class="route-summary"><Route /><h2>学习路线 · {{ selected.routeConfirmed ? '已确认样例' : '待确认草案' }}</h2><p>{{ selected.scope }}</p><p>{{ selected.background }}</p><p class="muted-copy">来源缺口：尚未绑定私人资料。路线是界面样例，不表示已评估你的基础。</p><RouterLink :to="`/goals/${selected.id}/edit`" class="text-link">调整目标</RouterLink><button v-if="!selected.routeConfirmed" class="primary-button" @click="selected.routeConfirmed = true; learning.notify()"><Check />确认样例路线</button><RouterLink v-else :to="`/study/${learning.data?.nodes[0]?.resourceId}`" class="primary-button">开始阅读<ArrowRight /></RouterLink></aside>
      <ol class="route-nodes"><li v-for="(node, index) in learning.data?.nodes" :key="node.id"><span class="node-number">{{ index + 1 }}</span><div><h2>{{ node.title }}</h2><p>{{ node.description }}</p><RouterLink :to="`/resources/${node.resourceId}`" class="text-link">查看关联阅读<ArrowRight /></RouterLink></div></li></ol>
    </div>
    <div v-else-if="routeView || route.params.goalId" class="empty-panel"><h2>找不到这个样例目标</h2><p>刷新后样例状态会重置。</p><RouterLink to="/goals" class="secondary-button">返回目标列表</RouterLink></div>
    <div v-else class="editorial-list"><article v-for="goal in learning.data?.goals" :key="goal.id"><span class="sample-tag">{{ goal.routeConfirmed ? '已确认样例路线' : '待确认' }}</span><h2>{{ goal.title }}</h2><p>{{ goal.scope }}</p><p class="muted-copy">起点 · {{ goal.background }}</p><RouterLink :to="`/routes/${goal.id}`" class="text-link">查看路线<ArrowRight /></RouterLink></article><div v-if="learning.data && !learning.data.goals.length" class="empty-panel"><h2>还没有目标</h2><p>可以建立目标，也可以直接去资料库阅读。</p><RouterLink to="/library" class="secondary-button">打开资料库</RouterLink></div></div>
  </section>
</template>
