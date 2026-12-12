<script setup lang="ts">
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ApiError } from '../api/client'
import { useAuthStore } from '../stores/auth'
import { AlertCircle, ArrowRight, LockKeyhole, UserRound } from 'lucide-vue-next'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()
const username = ref('')
const password = ref('')
const error = ref('')
const busy = ref(false)
const registered = route.query.registered === '1'

async function submit() {
  if (busy.value) return
  error.value = ''
  busy.value = true
  try {
    await auth.login(username.value, password.value)
    const target = typeof route.query.redirect === 'string' && route.query.redirect.startsWith('/') && !route.query.redirect.startsWith('//') ? route.query.redirect : '/learn'
    await router.replace(target)
  } catch (cause) {
    error.value = cause instanceof ApiError && cause.code === 'INVALID_CREDENTIALS' ? '用户名或密码不正确。' : cause instanceof Error ? cause.message : '登录失败，请重试。'
  } finally { busy.value = false }
}
</script>

<template>
  <main class="auth-screen">
    <section class="auth-card">
      <RouterLink class="brand-lockup" to="/login"><span class="brand-glyph"><i></i><i></i><i></i></span><strong>LearnWeave</strong></RouterLink>
      <div class="auth-heading"><h1>欢迎回来</h1><p>登录后继续你的学习</p></div>
      <div v-if="registered" class="notice" role="status">账号已创建，请使用新账号登录。</div>
      <div v-if="auth.loadError" class="notice notice-error"><AlertCircle :size="17" />{{ auth.loadError }}</div>
      <form class="form-stack" @submit.prevent="submit">
        <label class="field-label" for="username">用户名</label>
        <div class="field-wrap"><UserRound :size="17" /><input id="username" v-model.trim="username" autocomplete="username" required maxlength="32" placeholder="输入用户名" /></div>
        <label class="field-label" for="password">密码</label>
        <div class="field-wrap"><LockKeyhole :size="17" /><input id="password" v-model="password" type="password" autocomplete="current-password" required maxlength="72" placeholder="输入密码" /></div>
        <div v-if="error" class="notice notice-error" role="alert"><AlertCircle :size="17" />{{ error }}</div>
        <button class="primary-button full-button" :disabled="busy">{{ busy ? '正在登录…' : '登录' }}<ArrowRight :size="16" /></button>
      </form>
      <p class="auth-switch">还没有账号？ <RouterLink to="/register">创建账号</RouterLink></p>
    </section>
  </main>
</template>
