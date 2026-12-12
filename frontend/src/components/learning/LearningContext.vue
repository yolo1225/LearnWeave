<script setup lang="ts">
import { useLearningStore } from '../../stores/learning'
const learning = useLearningStore()
</script>
<template>
  <div class="learning-context">
    <h2>当前目标</h2><p>{{ learning.data?.goals[0]?.title || '还没有选择目标' }}</p>
    <RouterLink to="/goals" class="text-link">查看目标与路线</RouterLink>
    <h2>学习顺序</h2>
    <ol class="context-nodes"><li v-for="node in learning.data?.nodes" :key="node.id"><RouterLink :to="`/resources/${node.resourceId}`">{{ node.title }}</RouterLink><p>{{ node.description }}</p></li></ol>
    <h2>证据状态</h2><p>尚无独立验证记录。阅读与样例交互不表示已经掌握。</p>
    <RouterLink to="/learning-evidence" class="text-link">查看学习证据</RouterLink>
  </div>
</template>
