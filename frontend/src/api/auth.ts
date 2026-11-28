import { apiPost, apiRequest, readCsrfCookie, ApiError } from './client'

export { ApiError as AuthApiError } from './client'

export interface AuthUser {
  userId: string
  username: string
  displayName: string
  role: 'user' | 'admin' | string
  status: string
  learnerId: string | null
}

export function login(username: string, password: string) {
  return apiPost<AuthUser>('/auth/login', { username, password })
}

export function register(username: string, password: string, displayName: string) {
  return apiPost<AuthUser>('/auth/register', { username, password, displayName })
}

export function currentUser() {
  return apiRequest<AuthUser>('/auth/me')
}

export async function refreshSession(): Promise<boolean> {
  const token = readCsrfCookie()
  if (!token) return false
  try {
    await apiRequest<{ refreshed: boolean }>('/auth/refresh', {
      method: 'POST',
      headers: { 'X-CSRF-Token': token },
    })
    return true
  } catch (error) {
    if (error instanceof ApiError && error.status === 401) return false
    throw error
  }
}

export function logout() {
  return apiPost<{ loggedOut: boolean }>('/auth/logout')
}
