<script setup lang="ts">
import FormField from '../components/ui/FormField.vue'
import PasswordInput from '../components/ui/PasswordInput.vue'
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { write } from '../api/client'
import { useAuthStore } from '../stores/auth'
import { AlertCircle, Check, KeyRound, UserRound } from 'lucide-vue-next'
import ThemeSelect from '../components/ui/ThemeSelect.vue'

const auth = useAuthStore()
const router = useRouter()
const currentPassword = ref('')
const newPassword = ref('')
const error = ref('')
const message = ref('')
const busy = ref(false)

async function changePassword() {
  error.value = ''; message.value = ''; busy.value = true
  try {
    await write('/auth/password', 'PUT', { currentPassword: currentPassword.value, newPassword: newPassword.value })
    currentPassword.value = ''; newPassword.value = ''; auth.clear(); message.value = '密码已修改，请使用新密码重新登录。'
    window.setTimeout(() => { void router.replace('/login') }, 900)
  } catch (cause) { error.value = cause instanceof Error ? cause.message : '密码修改失败。' }
  finally { busy.value = false }
}
</script>

<template>
  <section class="page-content account-page">
    <div class="page-heading"><div><h1>账号设置</h1><p>管理个人信息、外观与登录安全。</p></div></div>
    <div class="account-layout">
      <div>
        <section class="settings-panel account-summary"><div class="account-large-avatar">{{ auth.user?.displayName.slice(0, 1) }}</div><div><h2>{{ auth.user?.displayName }}</h2><p>{{ auth.user?.username }}</p></div><span class="account-role">{{ auth.user?.role === 'admin' ? '管理员' : '学习者' }}</span></section>
        <section class="settings-panel appearance-panel"><div class="settings-title"><div><h2>外观偏好</h2><p>首次跟随系统；选择仅保存在当前设备，切换不会清除输入。</p></div></div><ThemeSelect /></section>
      </div>
      <section class="settings-panel password-panel">
        <div class="settings-title"><span class="settings-icon"><KeyRound :size="17" /></span><div><h2>修改密码</h2><p>修改后当前会话会退出，其他设备的旧会话也将失效。</p></div></div>
        <form class="settings-form" @submit.prevent="changePassword"><FormField id="currentPassword" v-slot="{ control }" label="当前密码"><PasswordInput v-bind="control" v-model="currentPassword" class="form-control" autocomplete="current-password" required maxlength="72" /></FormField><FormField id="newPassword" v-slot="{ control }" label="新密码"><PasswordInput v-bind="control" v-model="newPassword" class="form-control" autocomplete="new-password" required minlength="8" maxlength="72" /></FormField><p class="field-hint">至少 8 个字符；服务端同时限制 UTF-8 编码长度。</p><div v-if="error" class="notice notice-error"><AlertCircle :size="15" />{{ error }}</div><div v-if="message" class="notice"><Check :size="15" />{{ message }}</div><button class="primary-button" :disabled="busy"><KeyRound :size="15" />{{ busy ? '正在修改…' : '更新密码' }}</button></form>
      </section>
    </div>
    <div class="feature-boundary"><span><UserRound :size="15" /></span><p>账号注销和数据导出尚未接入服务，不提供模拟操作。</p></div>
  </section>
</template>
