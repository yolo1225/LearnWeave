<script setup lang="ts">
import { computed, watch, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, LogOut, Menu, ShieldCheck } from 'lucide-vue-next'
import { useAuthStore } from '../stores/auth'
import { useLearningStore } from '../stores/learning'
import { learningNavigation, adminNavigation, auxiliaryNavigation, isNavigationCurrent } from '../lib/navigation'
import SidePanel from '../components/ui/SidePanel.vue'
import ThemeToggle from '../components/ui/ThemeToggle.vue'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const learning = useLearningStore()
const mobileNav = ref(false)
const logoutError = ref('')
// A newly created conversation must keep the composer and its pending send alive.
const viewKey = computed(() => route.path.startsWith('/conversations/') ? '/learn' : route.path)
// Workspace routes are lazy SFCs. Warm only their code, never the user's data.
function warmRoute(path: string) {
  const component = router.resolve(path).matched.at(-1)?.components?.default
  if (typeof component === 'function' && component.length === 0) {
    const load = component as () => Promise<unknown>
    void load().catch(() => { /* The router handles errors on actual navigation. */ })
  }
}
const isAdmin = computed(() => route.path.startsWith('/admin/'))
const navigation = computed(() => isAdmin.value ? adminNavigation : learningNavigation)
const utilities = computed(() => auxiliaryNavigation.filter(item => !isAdmin.value || item.to === '/account'))
watch(() => route.fullPath, () => { mobileNav.value = false })
watch(() => auth.user?.userId, () => learning.clear())
async function logout() {
  logoutError.value = ''
  try { await auth.logout(); learning.clear(); await router.replace('/login') }
  catch (error) { logoutError.value = error instanceof Error ? error.message : '退出登录失败。' }
}
</script>
<template>
  <div class="product-shell">
    <a href="#main-content" class="skip-link">跳到主要内容</a>
    <nav class="product-rail" aria-label="主导航">
      <RouterLink to="/learn" class="product-mark" aria-label="LearnWeave 学习空间"><span class="weave-mark" aria-hidden="true"><i /><i /><i /></span></RouterLink>
      <RouterLink v-if="isAdmin" to="/learn" class="rail-link" aria-label="返回学习区" title="返回学习区"><ArrowLeft /></RouterLink>
      <RouterLink v-for="item in navigation" :key="item.to" :to="item.to" class="rail-link" :class="{ 'is-current': isNavigationCurrent(route.path, item.to) }" :aria-current="isNavigationCurrent(route.path, item.to) ? 'page' : undefined" :aria-label="item.label" :title="item.label" @pointerenter="warmRoute(item.to)" @focus="warmRoute(item.to)"><component :is="item.icon" /><span>{{ item.short }}</span></RouterLink>
      <div class="rail-spacer" />
      <RouterLink v-for="item in utilities" :key="item.to" :to="item.to" class="rail-link" :aria-label="item.label" :title="item.label" @pointerenter="warmRoute(item.to)" @focus="warmRoute(item.to)"><component :is="item.icon" /></RouterLink>
      <RouterLink v-if="auth.user?.role === 'admin' && !isAdmin" to="/admin/users" class="rail-link" aria-label="进入管理区" title="进入管理区"><ShieldCheck /></RouterLink>
      <ThemeToggle class="rail-link" />
      <button class="rail-link" aria-label="退出登录" title="退出登录" @click="logout"><LogOut /></button>
    </nav>
    <div class="product-main" :class="{ 'chat-open': viewKey === '/learn' }">
      <header class="product-topbar">
        <SidePanel v-model:open="mobileNav" title="工作区导航" description="选择要进入的学习或管理页面。">
          <template #trigger><button class="icon-control mobile-navigation" aria-label="打开导航"><Menu /></button></template>
          <nav class="drawer-navigation" aria-label="工作区导航">
            <RouterLink v-if="isAdmin" to="/learn">返回学习区</RouterLink>
            <RouterLink v-for="item in [...navigation, ...utilities]" :key="item.to" :to="item.to" :class="{ 'is-current': isNavigationCurrent(route.path, item.to) }" :aria-current="isNavigationCurrent(route.path, item.to) ? 'page' : undefined" @pointerenter="warmRoute(item.to)" @focus="warmRoute(item.to)"><component :is="item.icon" />{{ item.label }}<span v-if="item.mode === 'mock'" class="sample-tag">样例</span></RouterLink>
            <RouterLink v-if="auth.user?.role === 'admin' && !isAdmin" to="/admin/users">进入管理区</RouterLink>
            <button class="secondary-button" @click="logout">退出登录</button>
          </nav>
        </SidePanel>
        <div class="topbar-location"><span>LearnWeave</span><span aria-hidden="true">/</span><strong>{{ route.meta.title }}</strong></div>
        <div class="mobile-theme"><ThemeToggle /></div><RouterLink to="/account" class="profile-link" :aria-label="`账号设置：${auth.user?.displayName || ''}`">{{ auth.user?.displayName?.slice(0, 1) || '我' }}</RouterLink>
      </header>
      <p v-if="logoutError" class="notice notice-error" role="alert">{{ logoutError }}</p>
      <main id="main-content" class="product-content" tabindex="-1">
        <RouterView v-slot="{ Component }">
          <div :key="viewKey" class="workspace-view">
            <component :is="Component" />
          </div>
        </RouterView>
      </main>
    </div>
  </div>
</template>
