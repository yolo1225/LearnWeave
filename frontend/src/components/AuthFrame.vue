<script setup lang="ts">
import PublicHeader from './PublicHeader.vue'
import WeaveVisual from './WeaveVisual.vue'
</script>
<template>
  <div class="public-site auth-public"><PublicHeader compact /><main class="auth-layout"><section class="auth-story" aria-label="LearnWeave 学习空间"><p class="public-eyebrow">A SPACE FOR YOUR NEXT CHAPTER</p><h2>每一次好奇，<br />都值得<em>继续。</em></h2><p class="auth-story-description">把资料串成线索，把问题织成理解。<br />你的下一段学习，从这里展开。</p><WeaveVisual /><p class="auth-story-footer">LEARN AT YOUR OWN PACE. CONNECT IN YOUR OWN WAY.</p></section><section class="auth-form-panel"><div class="auth-form-content"><RouterView /></div><p class="auth-panel-footer">属于你的学习空间 · LearnWeave</p></section></main></div>
</template>
