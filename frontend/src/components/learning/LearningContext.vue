<script setup lang="ts">
import { Target, ChevronDown, Library, Bookmark, ArrowUpRight, ChartNoAxesCombined } from 'lucide-vue-next'
import { useLearningStore } from '../../stores/learning'
const learning = useLearningStore()
</script>
<template>
  <div class="learning-context">
    <p class="context-caption">样例 · 后端未接入</p>
    <details open>
      <summary><Target />目标与路线<ChevronDown /></summary>
      <template v-if="learning.data?.goals.length">
        <strong>{{ learning.data.goals[0]?.title }}</strong>
        <p>{{ learning.data.goals[0]?.routeConfirmed ? '路线已确认' : '路线待确认' }}</p>
        <ol class="route-steps">
          <li v-for="node in learning.data.nodes" :key="node.id">
            <RouterLink :to="`/resources/${node.resourceId}`">{{ node.title }}</RouterLink>
          </li>
        </ol>
      </template>
      <RouterLink to="/goals" class="text-link">管理目标<ArrowUpRight /></RouterLink>
    </details>
    <details open>
      <summary><Library />资料范围<ChevronDown /></summary>
      <p>样例回复未检索私人资料，也未联网。</p>
      <RouterLink to="/library" class="text-link">打开资料库<ArrowUpRight /></RouterLink>
    </details>
    <details open>
      <summary><Bookmark />学习记忆<ChevronDown /></summary>
      <p v-if="!Object.keys(learning.positions).length">还没有保存阅读位置。</p>
      <p v-for="(position, id) in learning.positions" :key="id">
        <RouterLink :to="`/study/${id}`">{{ learning.data?.resources.find(item => item.id === id)?.title }} · 第 {{ position + 1 }} 节</RouterLink>
      </p>
      <RouterLink to="/learning-memory" class="text-link">检查本次记录<ArrowUpRight /></RouterLink>
    </details>
    <RouterLink to="/learning-evidence" class="evidence-link"><ChartNoAxesCombined />学习证据 · 尚未验证</RouterLink>
  </div>
</template>
