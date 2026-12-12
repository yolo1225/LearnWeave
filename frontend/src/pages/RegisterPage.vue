<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { write } from '../api/client'
import { AlertCircle, ArrowRight } from 'lucide-vue-next'

const router = useRouter()
const username = ref('')
const displayName = ref('')
const password = ref('')
const error = ref('')
const busy = ref(false)

async function submit() {
  if (busy.value) return
  error.value = ''
  busy.value = true
  try {
    await write('/auth/register', 'POST', { username: username.value, displayName: displayName.value, password: password.value })
    await router.replace({ path: '/login', query: { registered: '1' } })
  } catch (cause) { error.value = cause instanceof Error ? cause.message : '创建账号失败，请重试。' }
  finally { busy.value = false }
}
</script>

<template>
  <main class="auth-screen">
    <section class="auth-card">
      <RouterLink class="brand-lockup" to="/login"><span class="brand-glyph"><i></i><i></i><i></i></span><strong>LearnWeave</strong></RouterLink>
      <div class="auth-heading"><h1>创建账号</h1><p>为你的学习建立一个私人空间</p></div>
      <form class="form-stack" @submit.prevent="submit">
        <label class="field-label" for="displayName">显示名称</label><div class="field-wrap"><input id="displayName" v-model.trim="displayName" autocomplete="name" required maxlength="128" placeholder="你希望如何称呼" /></div>
        <label class="field-label" for="username">用户名</label><div class="field-wrap"><input id="username" v-model.trim="username" autocomplete="username" required minlength="3" maxlength="32" pattern="[A-Za-z0-9_]+" placeholder="3–32 位字母、数字或下划线" /></div>
        <label class="field-label" for="password">密码</label><div class="field-wrap"><input id="password" v-model="password" type="password" autocomplete="new-password" required minlength="8" maxlength="72" placeholder="至少 8 个字符" /></div>
        <div v-if="error" class="notice notice-error" role="alert"><AlertCircle :size="17" />{{ error }}</div>
        <button class="primary-button full-button" :disabled="busy">{{ busy ? '正在创建…' : '创建账号' }}<ArrowRight :size="16" /></button>
      </form>
      <p class="auth-switch">已有账号？ <RouterLink to="/login">返回登录</RouterLink></p>
    </section>
  </main>
</template>
