<script setup lang="ts">
import Select from '../components/ui/Select.vue'
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ClipboardList, ArrowRight } from 'lucide-vue-next'
import SampleBoundary from '../components/learning/SampleBoundary.vue'
import { previewWorkspaces } from '../mocks/workspaces'
const route = useRoute()
const config = computed(() => previewWorkspaces[route.path])
const filter = ref('')
watch(() => route.path, () => { filter.value = config.value?.groups[0] || '' }, { immediate: true })
</script>
<template>
  <section v-if="config" class="page-content"><SampleBoundary /><div class="page-heading"><div><h1>{{ route.meta.title }}</h1><p>{{ config.description }}</p></div></div><div class="task-toolbar"><h2>{{ config.heading }}</h2><label>查看范围<Select v-model="filter" :options="config.groups.map(group => ({ value: group, label: group }))" aria-label="查看范围" /></label></div><div class="task-column-labels" aria-hidden="true"><span v-for="column in config.columns" :key="column">{{ column }}</span></div><div class="empty-panel"><ClipboardList /><h2>暂无{{ filter === '全部' ? '' : filter }}记录</h2><p>{{ config.empty }}</p><RouterLink :to="config.action.to" class="text-link">{{ config.action.label }}<ArrowRight /></RouterLink></div></section>
</template>
