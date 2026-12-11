<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
import AuthPage from './components/AuthPage.vue'
import OverviewPage from './components/OverviewPage.vue'
import UploadQueuePanel from './components/UploadQueuePanel.vue'
import { clearUploadQueue, restoreUploadQueue } from './stores/uploadQueue'
import LearningPages from './components/LearningPages.vue'
import PlatformConfigPage from './components/PlatformConfigPage.vue'
import { AuthApiError, currentUser as fetchCurrentUser, logout as logoutRequest, refreshSession, type AuthUser } from './api/auth'

const activeNav = ref('学习总览')
const toast = ref('')
const navItems = ['学习总览', '我的路线', '资料库', '练习与测验', '学习目标']
const authReady = ref(false)
const routePath = ref(window.location.pathname)
const user = ref<AuthUser | null>(null)
const authNotice = ref('')
const authServiceMessage = ref('')
const logoutPending = ref(false)
function notify(message: string) { toast.value = message; window.setTimeout(() => { toast.value = '' }, 2400) }
function handlePageNavigate(destination: string) {
  if (destination === '/login' || destination === '/register') {
    if (destination === '/login') { clearUploadQueue(); user.value = null }
    navigate(destination)
    return
  }
  activeNav.value = destination
}
function navigate(path: '/login' | '/register' | '/', replace = false) {
  if (replace) window.history.replaceState({}, '', path)
  else window.history.pushState({}, '', path)
  routePath.value = path
  authServiceMessage.value = ''
}
async function restoreIdentity() {
  const path = ['/login', '/register'].includes(window.location.pathname) ? window.location.pathname : '/'
  try {
    try {
      user.value = await fetchCurrentUser()
    } catch (error) {
      if (!(error instanceof AuthApiError) || error.status !== 401) throw error
      if (!await refreshSession()) throw error
      user.value = await fetchCurrentUser()
    }
    if (user.value) void restoreUploadQueue(user.value.userId)
    if (path !== '/') navigate('/', true)
  } catch (error) {
    user.value = null
    if (error instanceof AuthApiError && error.status !== 401) {
      authServiceMessage.value = error.message
      if (path === '/') navigate('/login', true)
      else routePath.value = path
    } else if (path === '/') {
      navigate('/login', true)
    } else {
      routePath.value = path
    }
  } finally {
    authReady.value = true
  }
}
function onPopState() {
  routePath.value = window.location.pathname
  if (user.value && ['/login', '/register'].includes(routePath.value)) navigate('/', true)
  else if (!user.value && !['/login', '/register'].includes(routePath.value)) navigate('/login', true)
}
function onAuthenticated(identity: AuthUser) {
  user.value = identity
  void restoreUploadQueue(identity.userId)
  authNotice.value = ''
  authServiceMessage.value = ''
  navigate('/')
}
function onRegistered() {
  authNotice.value = '账户创建成功，请登录以进入你的学习空间。'
  navigate('/login')
}
async function signOut() {
  logoutPending.value = true
  try {
    await logoutRequest()
    clearUploadQueue()
    user.value = null
    authNotice.value = '你已安全退出。'
    navigate('/login')
  } catch (error) {
    notify(error instanceof Error ? error.message : '退出失败，请重试。')
  } finally {
    logoutPending.value = false
  }
}
onMounted(() => {
  window.addEventListener('popstate', onPopState)
  void restoreIdentity()
})
onUnmounted(() => window.removeEventListener('popstate', onPopState))
</script>
<template>
  <div v-if="!authReady" class="auth-boot" role="status"><span class="boot-mark">▥</span><span>正在安全地连接你的学习空间…</span></div>
  <AuthPage
    v-else-if="routePath === '/login' || routePath === '/register'"
    :mode="routePath === '/register' ? 'register' : 'login'"
    :notice="authNotice"
    :service-message="authServiceMessage"
    @navigate="handlePageNavigate($event)"
    @authenticated="onAuthenticated"
    @registered="onRegistered"
  />
  <div v-else class="app-shell">
    <aside class="sidebar">
      <a class="brand" href="/" aria-label="LearnWeave 首页" @click.prevent="activeNav = '学习总览'"><span class="brand-mark">▥</span><span class="brand-name">learnweave<span>.</span></span></a>
      <div class="workspace-label">学习空间</div>
      <nav class="main-nav" aria-label="主导航">
        <button v-for="(item,index) in navItems" :key="item" :aria-label="item" class="nav-item" :class="{selected:activeNav===item}" @click="activeNav=item"><span class="nav-icon" aria-hidden="true">{{ ['▦','☷','▤','☑','◎'][index] }}</span><span>{{ item }}</span><i v-if="activeNav===item"></i></button>
        <div v-if="user?.role === 'admin'" class="workspace-label admin-nav-label">管理</div>
        <button v-if="user?.role === 'admin'" class="nav-item" :class="{selected:activeNav==='平台配置'}" @click="activeNav='平台配置'"><span class="nav-icon" aria-hidden="true">⚙</span><span>平台配置</span><i v-if="activeNav==='平台配置'"></i></button>
      </nav>
      <div class="sidebar-bottom">
        <button class="help-link" @click="notify('帮助与反馈入口正在准备中')"><span>?</span>帮助与反馈</button>
        <div class="profile-card"><div class="avatar">{{ user?.displayName?.slice(0,1) || '学' }}</div><div class="profile-copy"><strong>{{ user?.displayName || user?.username }}</strong><span>{{ user?.username }}</span></div><button class="logout-button" type="button" :disabled="logoutPending" @click="signOut">{{ logoutPending ? '退出中…' : '退出' }}</button></div>
      </div>
    </aside>
    <main class="main-area">
      <header class="topbar"><div class="breadcrumb"><span>学习空间</span><i>/</i><strong>{{ activeNav }}</strong></div><div class="top-actions"><span class="today-label"><i></i>{{ user?.displayName || '已登录' }}</span><button class="icon-button" aria-label="通知" @click="notify('暂时没有新通知')">♧</button></div></header>
      <PlatformConfigPage v-if="activeNav==='平台配置' && user?.role==='admin'" />
      <OverviewPage :key="user?.username" v-else-if="activeNav==='学习总览'" :display-name="user?.displayName || user?.username || '学习者'" @navigate="handlePageNavigate" @notify="notify"/><LearningPages v-else-if="activeNav!=='平台配置'" :key="user?.username" :page="activeNav" @navigate="handlePageNavigate" @notify="notify"/>
    </main>
    <UploadQueuePanel />
    <Transition name="toast"><div v-if="toast" class="toast-message" role="status"><span>✓</span>{{ toast }}</div></Transition>
  </div>
</template>
