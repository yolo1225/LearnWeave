<script setup lang="ts">
import InputGroup from '../components/ui/InputGroup.vue'
import FormField from '../components/ui/FormField.vue'
import Input from '../components/ui/Input.vue'
import PasswordInput from '../components/ui/PasswordInput.vue'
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
  <div class="auth-form-page">
    <p class="public-eyebrow">START YOUR OWN THREAD</p>
    <div class="auth-heading"><h1>创建账号</h1><p>为你的学习建立一个私人空间</p></div>
    <form class="form-stack" @submit.prevent="submit">
      <FormField id="displayName" v-slot="{ control }" label="显示名称"><InputGroup><Input v-bind="control" v-model.trim="displayName" autocomplete="name" required maxlength="128" placeholder="你希望如何称呼" /></InputGroup></FormField>
      <FormField id="username" v-slot="{ control }" label="用户名"><InputGroup><Input v-bind="control" v-model.trim="username" autocomplete="username" required minlength="3" maxlength="32" pattern="[A-Za-z0-9_]+" placeholder="3–32 位字母、数字或下划线" /></InputGroup></FormField>
      <FormField id="password" v-slot="{ control }" label="密码"><InputGroup><PasswordInput v-bind="control" v-model="password" autocomplete="new-password" required minlength="8" maxlength="72" placeholder="至少 8 个字符" /></InputGroup></FormField>
      <div v-if="error" class="notice notice-error" role="alert"><AlertCircle :size="17" />{{ error }}</div>
      <button class="primary-button full-button" :disabled="busy">{{ busy ? '正在创建…' : '创建账号' }}<ArrowRight :size="16" /></button>
    </form>
    <p class="auth-switch">已有账号？ <RouterLink to="/login">返回登录</RouterLink></p>
  </div>
</template>
