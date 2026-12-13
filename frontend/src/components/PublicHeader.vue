<script setup lang="ts">
import { Github } from 'lucide-vue-next'
import ThemeToggle from './ui/ThemeToggle.vue'
import ThemeSelect from './ui/ThemeSelect.vue'
defineProps<{ compact?: boolean }>()
</script>
<template>
  <header class="public-header">
    <RouterLink class="public-brand" to="/" aria-label="LearnWeave 首页"><span class="weave-mark" aria-hidden="true"><i /><i /><i /></span>LearnWeave<span class="brand-dot">.</span></RouterLink>
    <nav v-if="!compact" class="public-nav" aria-label="首页导航"><a href="#possibilities">产品能力</a><a href="#how-it-works">如何开始</a></nav>
    <div class="public-header-actions"><ThemeToggle class="compact-theme" /><div class="wide-theme"><ThemeSelect /></div><a v-if="!compact" class="icon-control public-github" href="https://github.com/yolo1225/LearnWeave" target="_blank" rel="noopener noreferrer" aria-label="GitHub 仓库（新窗口打开）" title="GitHub 仓库"><Github :size="20" :stroke-width="1.75" aria-hidden="true" /></a><RouterLink v-if="!compact" class="public-login" to="/login">登录 <span aria-hidden="true">↗</span></RouterLink><RouterLink v-else class="public-back" to="/">返回首页 <span aria-hidden="true">↗</span></RouterLink></div>
  </header>
</template>
