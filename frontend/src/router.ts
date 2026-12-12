import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from './stores/auth'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', name: 'home', component: () => import('./pages/HomePage.vue'), meta: { public: true, title: '连接知识，织成理解' } },
    { path: '/', component: () => import('./components/AuthFrame.vue'), children: [
      { path: '/login', name: 'login', component: () => import('./pages/LoginPage.vue'), meta: { guest: true, title: '登录' } },
      { path: '/register', name: 'register', component: () => import('./pages/RegisterPage.vue'), meta: { guest: true, title: '创建账号' } },
    ] },
    { path: '/', component: () => import('./layouts/WorkspaceLayout.vue'), children: [
      { path: 'library', name: 'library', component: () => import('./pages/LibraryPage.vue'), meta: { dataMode: 'real', title: '资料库' } },
      { path: 'collections/:collectionId', name: 'collection', component: () => import('./pages/CollectionPage.vue'), meta: { dataMode: 'real', title: '资料集合' } },
      { path: 'sources/:sourceId', name: 'source', component: () => import('./pages/SourcePage.vue'), meta: { dataMode: 'real', title: '来源详情' } },
      { path: 'sources/:sourceId/review', name: 'source-review', component: () => import('./pages/PdfReviewPage.vue'), meta: { dataMode: 'real', title: 'PDF 校对' } },
      { path: 'search/:collectionId', name: 'search', component: () => import('./pages/SearchPage.vue'), meta: { dataMode: 'real', title: '资料搜索' } },
      { path: 'account', name: 'account', component: () => import('./pages/AccountPage.vue'), meta: { dataMode: 'real', title: '账号设置' } },
      { path: 'admin/users', name: 'admin-users', component: () => import('./pages/AdminUsersPage.vue'), meta: { dataMode: 'real', title: '账号管理', admin: true } },
      { path: 'admin/platform', name: 'admin-platform', component: () => import('./pages/AdminPlatformPage.vue'), meta: { dataMode: 'real', title: '平台配置', admin: true } },
      { path: 'admin/embedding', name: 'admin-embedding', component: () => import('./pages/AdminEmbeddingPage.vue'), meta: { dataMode: 'real', title: '向量配置', admin: true } },
      { path: 'learn', component: () => import('./pages/LearnPage.vue'), meta: { title: '学习对话', dataMode: 'mock' } },
      { path: 'conversations/:conversationId', component: () => import('./pages/LearnPage.vue'), meta: { title: '学习对话', dataMode: 'mock' } },
      { path: 'goals', component: () => import('./pages/GoalsPage.vue'), meta: { title: '目标与路线', dataMode: 'mock' } },
      { path: 'goals/new', component: () => import('./pages/GoalsPage.vue'), meta: { title: '建立目标', dataMode: 'mock' } },
      { path: 'goals/:goalId/edit', component: () => import('./pages/GoalsPage.vue'), meta: { title: '调整目标', dataMode: 'mock' } },
      { path: 'routes/:routeId', component: () => import('./pages/GoalsPage.vue'), meta: { title: '学习路线', dataMode: 'mock' } },
      { path: 'resources', component: () => import('./pages/ResourcesPage.vue'), meta: { title: '学习资源', dataMode: 'mock' } },
      { path: 'resources/:resourceId', component: () => import('./pages/ResourcesPage.vue'), meta: { title: '资源详情', dataMode: 'mock' } },
      { path: 'study/:resourceId', component: () => import('./pages/ResourcesPage.vue'), meta: { title: '专注学习', dataMode: 'mock' } },
      { path: 'practice', component: () => import('./pages/PracticePage.vue'), meta: { title: '练习与实训', dataMode: 'mock' } },
      { path: 'practice/sql/:taskId', component: () => import('./pages/PracticePage.vue'), meta: { title: 'SQL 实践', dataMode: 'mock' } },
      { path: 'learning-evidence', component: () => import('./pages/EvidencePage.vue'), meta: { title: '学习证据', dataMode: 'mock' } },
      { path: 'learning-memory', component: () => import('./pages/EvidencePage.vue'), meta: { title: '学习记忆', dataMode: 'mock' } },
      { path: 'mistakes', component: () => import('./pages/TaskWorkspacePage.vue'), meta: { title: '错题与巩固', dataMode: 'mock' } },
      { path: 'tasks', component: () => import('./pages/TaskWorkspacePage.vue'), meta: { title: '我的任务', dataMode: 'mock' } },
      { path: 'admin/tasks', component: () => import('./pages/TaskWorkspacePage.vue'), meta: { title: '运行与费用', admin: true, dataMode: 'mock' } },
      { path: 'admin/quality', component: () => import('./pages/TaskWorkspacePage.vue'), meta: { title: '质量与评测', admin: true, dataMode: 'mock' } },
      { path: 'admin/content', component: () => import('./pages/TaskWorkspacePage.vue'), meta: { title: '示例内容维护', admin: true, dataMode: 'mock' } },
      { path: 'not-found', component: () => import('./pages/UnavailablePage.vue'), meta: { dataMode: 'real', title: '页面不存在' } },
      { path: 'access-denied', component: () => import('./pages/UnavailablePage.vue'), meta: { dataMode: 'real', title: '无权访问' } },
    ] },
    { path: '/:pathMatch(.*)*', redirect: '/not-found' },
  ],
})

router.beforeEach(async (to) => {
  const auth = useAuthStore()
  if (to.meta.public) return true
  await auth.load()
  if (to.meta.guest) return auth.user ? '/learn' : true
  if (!auth.user) return { name: 'login', query: { redirect: to.fullPath } }
  if (to.meta.admin && auth.user.role !== 'admin') return { path: '/access-denied' }
  return true
})

router.afterEach((to) => { document.title = `${String(to.meta.title || '学习空间')} · LearnWeave` })

export default router
