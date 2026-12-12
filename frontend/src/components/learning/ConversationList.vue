<script setup lang="ts">
import { Plus, MessageSquare } from 'lucide-vue-next'
import { useRouter } from 'vue-router'
import { useLearningStore } from '../../stores/learning'
const router = useRouter()
const learning = useLearningStore()
async function start() { await router.push(`/conversations/${learning.createConversation()}`) }
</script>
<template>
  <div class="conversation-list">
    <button class="secondary-button" @click="start"><Plus />新对话</button>
    <p class="section-label">本次会话 · 样例</p>
    <nav aria-label="会话列表"><RouterLink v-for="conversation in learning.conversations" :key="conversation.id" :to="`/conversations/${conversation.id}`"><MessageSquare /><span>{{ conversation.title }}</span></RouterLink></nav>
    <p v-if="!learning.conversations.length" class="muted-copy">还没有对话。发送一个问题开始，历史仅保留在本次内存会话。</p>
    <RouterLink to="/learning-memory" class="text-link">学习上下文与记忆</RouterLink>
  </div>
</template>
