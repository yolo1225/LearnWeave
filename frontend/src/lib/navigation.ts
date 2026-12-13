import { MessageSquare, Route, BookOpen, Library, ListChecks, ChartNoAxesCombined, Settings, ShieldCheck, SlidersHorizontal, Cpu, ClipboardList, Database, FileCheck } from 'lucide-vue-next'

// Navigation and capability labels have one source; no business data is defined here.
export const learningNavigation = [
  { to: '/learn', label: '学习对话', short: '对话', icon: MessageSquare, mode: 'mock' },
  { to: '/goals', label: '目标与路线', short: '路线', icon: Route, mode: 'mock' },
  { to: '/resources', label: '学习资源', short: '资源', icon: BookOpen, mode: 'mock' },
  { to: '/library', label: '资料库', short: '资料', icon: Library, mode: 'real' },
  { to: '/practice', label: '练习与实训', short: '实训', icon: ListChecks, mode: 'mock' },
  { to: '/learning-evidence', label: '学习证据', short: '学情', icon: ChartNoAxesCombined, mode: 'mock' },
]
export const adminNavigation = [
  { to: '/admin/users', label: '账号管理', short: '账号', icon: ShieldCheck, mode: 'real' },
  { to: '/admin/platform', label: '平台配置', short: '平台', icon: SlidersHorizontal, mode: 'real' },
  { to: '/admin/embedding', label: '向量配置', short: '向量', icon: Cpu, mode: 'real' },
  { to: '/admin/tasks', label: '运行与费用', short: '费用', icon: ClipboardList, mode: 'mock' },
  { to: '/admin/quality', label: '质量与评测', short: '评测', icon: FileCheck, mode: 'mock' },
  { to: '/admin/content', label: '示例内容维护', short: '内容', icon: Database, mode: 'mock' },
]
export const auxiliaryNavigation = [
  { to: '/tasks', label: '我的任务', icon: ClipboardList, mode: 'mock' },
  { to: '/account', label: '账号设置', icon: Settings, mode: 'real' },
]

const relatedPaths: Record<string, string[]> = {
  '/learn': ['/learn', '/conversations/'],
  '/goals': ['/goals', '/routes/'],
  '/resources': ['/resources', '/study/'],
  '/library': ['/library', '/collections/', '/sources/', '/search/'],
  '/practice': ['/practice', '/assessments/', '/attempts/', '/mistakes'],
  '/learning-evidence': ['/learning-evidence', '/learning-memory'],
}
export function isNavigationCurrent(path: string, target: string) {
  return (relatedPaths[target] || [target]).some((prefix) => path === prefix || path.startsWith(prefix.endsWith('/') ? prefix : `${prefix}/`))
}
