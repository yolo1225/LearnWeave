<script setup lang="ts">
import { ArrowRight, ArrowDown, FileText, MessageCircle, Route, ArrowUpRight } from 'lucide-vue-next'
import PublicHeader from '../components/PublicHeader.vue'
import WeaveVisual from '../components/WeaveVisual.vue'
import { useAuthStore } from '../stores/auth'
const auth = useAuthStore()
const features = [
  { number: '01', icon: FileText, title: '给零散资料，一个归处。', description: '把笔记、文档放入个人集合。读取解析正文，在检索结果中回到原始依据。', status: '资料集合 / 正文读取 / 来源检索' },
  { number: '02', icon: MessageCircle, title: '让每个问题，接着上一次。', description: '以持续对话连接目标、资料与学习上下文，让思考沿着自己的节奏展开。', status: '产品方向 · 当前为交互样例' },
  { number: '03', icon: Route, title: '从看懂，走向真正会用。', description: '用路线组织学习，用练习发现缺口，再回到需要巩固的知识。', status: '产品方向 · 当前为交互样例' },
]
</script>
<template>
  <div class="public-site">
    <a class="skip-link" href="#home-main">跳到主要内容</a>
    <PublicHeader />
    <main id="home-main">
      <section class="home-hero">
        <div class="hero-copy"><p class="public-eyebrow"><span class="tiny-dot" /> 为好奇心，织一条路</p><h1>知识不止于收集。<br />让它，<em>连接成理解。</em></h1><p class="hero-description">从一份资料、一个问题开始。<br />在你的学习空间里，把零散的知识，织成自己的脉络。</p><div class="hero-actions"><RouterLink class="primary-button public-cta" :to="auth.user ? '/learn' : '/register'">{{ auth.user ? '进入学习空间' : '创建我的学习空间' }}<ArrowRight :size="18" /></RouterLink><a class="hero-secondary" href="#possibilities">探索 LearnWeave <ArrowDown :size="16" /></a></div><p class="hero-footnote">你的资料，你的节奏，你的下一步。</p></div>
        <div class="hero-art"><WeaveVisual /></div>
        <div class="hero-bottom"><span>COLLECT. CONNECT. UNDERSTAND.</span><span>把好奇，变成前进的方向 <ArrowDown :size="14" /></span></div>
      </section>
      <section id="possibilities" class="public-section capabilities"><div class="section-intro"><p class="public-eyebrow">LESS SCATTER. MORE CONNECTION.</p><h2>不是更多的收藏，<br />是更清晰的脉络。</h2><p>从资料到理解，每一步都有自己的位置。</p></div><div class="capability-grid"><article v-for="feature in features" :key="feature.number" class="capability"><div class="capability-top"><component :is="feature.icon" :size="24" :stroke-width="1.5" /><span>{{ feature.number }}</span></div><h3>{{ feature.title }}</h3><p>{{ feature.description }}</p><small>{{ feature.status }}</small></article></div></section>
      <section id="how-it-works" class="public-section home-start"><div><p class="public-eyebrow">YOUR NEXT CHAPTER</p><h2>不用一次想清所有事。<br /><em>先从一个问题开始。</em></h2></div><div class="start-copy"><p>创建账号，整理第一份资料。<br />让每一次学习，都有可以回来的地方。</p><RouterLink class="primary-button public-cta" :to="auth.user ? '/library' : '/register'">{{ auth.user ? '打开我的资料库' : '开始新的篇章' }}<ArrowUpRight :size="18" /></RouterLink></div></section>
    </main>
    <footer class="public-footer"><RouterLink class="public-brand" to="/">LearnWeave<span class="brand-dot">.</span></RouterLink><span>将知识织成自己的脉络。</span><span>© {{ new Date().getFullYear() }} LearnWeave</span></footer>
  </div>
</template>
