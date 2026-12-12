import { request, write } from './client'
import type { AdminUser, PlatformSnapshot } from './types'

export const listUsers = (status?: string, after?: string) => {
  const query = new URLSearchParams({ limit: '20' })
  if (status) query.set('status', status)
  if (after) query.set('after', after)
  return request<{ items: AdminUser[]; nextCursor: string | null }>(`/admin/users?${query}`)
}
export const updateUserStatus = (user: AdminUser, status: 'active' | 'disabled', adminPassword: string) => write<AdminUser>(`/admin/users/${user.userId}/status`, 'PATCH', { status, expectedVersion: user.version, adminPassword })
export const updateUserRole = (user: AdminUser, role: 'user' | 'admin', adminPassword: string) => write<AdminUser>(`/admin/users/${user.userId}/role`, 'PUT', { role, expectedVersion: user.version, adminPassword })
export const resetUserPassword = (id: string, password: string, adminPassword: string) => write<{ reset: boolean }>(`/admin/users/${id}/reset-password`, 'POST', { password, adminPassword })
export const revokeUserSessions = (id: string, adminPassword: string) => write<{ revoked: boolean }>(`/admin/users/${id}/revoke-sessions`, 'POST', { adminPassword })

export const getPlatformConfig = () => request<PlatformSnapshot>('/admin/platform-config')
export const getPlatformHistory = () => request<PlatformSnapshot[]>('/admin/platform-config/revisions')
export const updatePlatformConfig = (value: Record<string, unknown>) => write<PlatformSnapshot>('/admin/platform-config', 'PUT', value)
export const getEmbeddingConfig = () => request<Record<string, unknown>>('/admin/embedding-config')
export const updateEmbeddingConfig = (value: Record<string, unknown>) => write<Record<string, unknown>>('/admin/embedding-config', 'PUT', value)
