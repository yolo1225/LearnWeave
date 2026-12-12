import { defineStore } from 'pinia'
import { request, write } from '../api/client'
import type { Identity } from '../api/types'

export const useAuthStore = defineStore('auth', {
  state: () => ({ user: null as Identity | null, loaded: false, loading: false, loadError: '' }),
  actions: {
    async load() {
      if (this.loaded || this.loading) return
      this.loading = true
      this.loadError = ''
      try {
        this.user = await request<Identity>('/auth/me')
      } catch (error) {
        if (error instanceof Error && 'status' in error && error.status === 401) {
          try {
            await write('/auth/refresh', 'POST')
            this.user = await request<Identity>('/auth/me')
          } catch (refreshError) {
            if (!(refreshError instanceof Error && 'status' in refreshError && refreshError.status === 401)) this.loadError = refreshError instanceof Error ? refreshError.message : '登录状态暂不可用。'
            this.user = null
          }
        } else {
          this.loadError = error instanceof Error ? error.message : '无法读取当前账号。'
        }
      } finally {
        this.loaded = true
        this.loading = false
      }
    },
    async login(username: string, password: string) {
      this.user = await write<Identity>('/auth/login', 'POST', { username, password })
      this.loaded = true
    },
    async logout() {
      await write('/auth/logout', 'POST')
      this.user = null
      this.loaded = true
    },
    clear() { this.user = null; this.loaded = true },
  },
})
