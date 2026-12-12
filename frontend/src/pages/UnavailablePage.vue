<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { ShieldCheck, FileQuestion } from 'lucide-vue-next'
const route = useRoute()
const denied = computed(() => route.path === '/access-denied')
</script>
<template>
  <section class="page-content"><div class="empty-panel"><ShieldCheck v-if="denied" /><FileQuestion v-else /><h1>{{ denied ? '当前账号无法进入此区域' : '这个页面不存在' }}</h1><p>{{ denied ? '如需管理权限，请联系维护者。界面不会展示无权访问的对象内容。' : '链接可能已变化，请从工作区继续。' }}</p><RouterLink to="/learn" class="primary-button">返回学习空间</RouterLink></div></section>
</template>
