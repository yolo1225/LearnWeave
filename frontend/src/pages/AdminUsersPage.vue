<script setup lang="ts">
import Select from '../components/ui/Select.vue'
import { onMounted, ref } from 'vue'
import { ApiError } from '../api/client'
import { listUsers, resetUserPassword, revokeUserSessions, updateUserRole, updateUserStatus } from '../api/admin'
import type { AdminUser } from '../api/types'
import AdminReauthDialog from '../components/ui/AdminReauthDialog.vue'
import { AlertCircle, ChevronDown, LoaderCircle, RefreshCw, RotateCcw, Shield, UserRound, UserRoundX } from 'lucide-vue-next'

type Action = 'status' | 'role' | 'revoke' | 'reset'
interface PendingAction { action: Action; user: AdminUser; status?: 'active' | 'disabled'; role?: 'user' | 'admin' }

const users = ref<AdminUser[]>([])
const nextCursor = ref<string | null>(null)
const statusFilter = ref('')
const loading = ref(true)
const busy = ref(false)
const error = ref('')
const pending = ref<PendingAction | null>(null)

async function refresh(append = false) {
  loading.value = true; error.value = ''
  try {
    const page = await listUsers(statusFilter.value || undefined, append ? nextCursor.value || undefined : undefined)
    users.value = append ? [...users.value, ...page.items] : page.items
    nextCursor.value = page.nextCursor
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '账号列表暂时无法读取。'
    if (cause instanceof ApiError && cause.status === 403) error.value = '当前账号没有管理员权限。'
  } finally { loading.value = false }
}

function loadNextPage() { void refresh(true) }
function refreshUsers() { void refresh() }
function refreshClick() { void refresh() }

function askStatus(user: AdminUser) { pending.value = { action: 'status', user, status: user.status === 'active' ? 'disabled' : 'active' } }
function askRole(user: AdminUser) { pending.value = { action: 'role', user, role: user.role === 'admin' ? 'user' : 'admin' } }
function askRevoke(user: AdminUser) { pending.value = { action: 'revoke', user } }
function askReset(user: AdminUser) { pending.value = { action: 'reset', user } }

function describeAction(action: PendingAction) {
  const name = action.user.displayName
  if (action.action === 'status') return { title: `${action.status === 'active' ? '启用' : '停用'}账号？`, description: `即将${action.status === 'active' ? '启用' : '停用'}账号 ${name}。此操作会更新账号版本并影响后续访问。`, confirmText: action.status === 'active' ? '启用账号' : '停用账号' }
  if (action.action === 'role') return { title: '更改账号角色？', description: `即将将 ${name} 的角色更改为${action.role === 'admin' ? '管理员' : '学习者'}。管理员页面会按新的服务端角色开放或隐藏。`, confirmText: '更改角色' }
  if (action.action === 'revoke') return { title: '撤销全部会话？', description: `将撤销 ${name} 的所有登录会话，旧会话不能再访问受保护页面。`, confirmText: '撤销会话' }
  return { title: '重置账号密码？', description: `为 ${name} 设置新密码并使旧会话失效。`, confirmText: '重置密码' }
}

async function execute(credentials: { adminPassword: string; password?: string }) {
  const action = pending.value
  if (!action || busy.value) return
  busy.value = true; error.value = ''
  try {
    if (action.action === 'status' && action.status) {
      const updated = await updateUserStatus(action.user, action.status, credentials.adminPassword)
      users.value = users.value.map((item) => item.userId === action.user.userId ? updated : item)
    } else if (action.action === 'role' && action.role) {
      const updated = await updateUserRole(action.user, action.role, credentials.adminPassword)
      users.value = users.value.map((item) => item.userId === action.user.userId ? updated : item)
    } else if (action.action === 'revoke') {
      await revokeUserSessions(action.user.userId, credentials.adminPassword)
      error.value = `已提交 ${action.user.displayName} 的会话撤销。`
    } else if (action.action === 'reset' && credentials.password) {
      await resetUserPassword(action.user.userId, credentials.password, credentials.adminPassword)
      error.value = `已重置 ${action.user.displayName} 的密码。`
    }
    pending.value = null
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : '账号管理操作未完成。'
    if (cause instanceof ApiError && cause.status === 409) await refresh()
  } finally { busy.value = false }
}

onMounted(() => { void refresh() })
</script>

<template>
  <section class="page-content users-page">
    <div class="page-heading"><div><h1>账号管理</h1><p>查询账号状态，变更角色或管理登录会话。</p></div><button class="secondary-button" :disabled="loading" @click="refreshClick"><RefreshCw :size="15" />刷新</button></div>
    <div class="admin-toolbar"><label for="status-filter">账号状态</label><Select id="status-filter" v-model="statusFilter" class="admin-filter" :options="[{ value: '', label: '全部状态' }, { value: 'active', label: '启用' }, { value: 'disabled', label: '停用' }]" @change="refreshUsers" /><span v-if="!loading && !error" role="status">已加载 {{ users.length }} 个账号</span></div>
    <div v-if="error" class="notice" :class="error.includes('失败') || error.includes('权限') ? 'notice-error' : ''" role="status"><AlertCircle v-if="error.includes('失败') || error.includes('权限')" :size="16" />{{ error }}</div>
    <div v-if="loading" class="loading-panel"><LoaderCircle class="spin" :size="20" />正在读取账号</div>
    <div v-else-if="users.length === 0" class="empty-panel"><div class="empty-symbol"><UserRound :size="21" /></div><h2>没有符合条件的账号</h2><p>服务端返回了空列表。</p></div>
    <div v-else class="user-list"><article v-for="user in users" :key="user.userId" class="user-row"><div class="user-row-avatar">{{ user.displayName.slice(0, 1) }}</div><div class="user-row-copy"><strong>{{ user.displayName }}</strong><small>{{ user.username }} · {{ user.status === 'active' ? '已启用' : '已停用' }} · 版本 {{ user.version }}</small></div><span class="role-pill">{{ user.role === 'admin' ? '管理员' : '学习者' }}</span><div class="user-actions"><button class="secondary-button small-button" :disabled="busy" @click="askStatus(user)">{{ user.status === 'active' ? '停用账号' : '启用账号' }}</button><button class="icon-control compact-control" :disabled="busy" :aria-label="`更改 ${user.displayName} 角色`" :title="user.role === 'admin' ? '降为学习者' : '提升为管理员'" @click="askRole(user)"><Shield :size="15" /></button><button class="icon-control compact-control" :disabled="busy" :aria-label="`重置 ${user.displayName} 密码`" title="重置密码" @click="askReset(user)"><RotateCcw :size="15" /></button><button class="icon-control compact-control" :disabled="busy" :aria-label="`撤销 ${user.displayName} 会话`" title="撤销会话" @click="askRevoke(user)"><UserRoundX :size="15" /></button></div></article><button v-if="nextCursor" class="load-more-button" :disabled="loading" @click="loadNextPage">加载下一页 <ChevronDown :size="14" /></button></div>
    <AdminReauthDialog v-if="pending" :open="true" :title="describeAction(pending).title" :description="describeAction(pending).description" :confirm-text="describeAction(pending).confirmText" :requires-new-password="pending.action === 'reset'" :busy="busy" @update:open="(open) => { if (!open && !busy) pending = null }" @confirm="execute" />
  </section>
</template>
