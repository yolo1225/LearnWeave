<script setup lang="ts">
import PasswordInput from './PasswordInput.vue'
import { ref, watch } from 'vue'
import { AlertDialogCancel, AlertDialogContent, AlertDialogDescription, AlertDialogOverlay, AlertDialogPortal, AlertDialogRoot, AlertDialogTitle } from 'reka-ui'
import Button from './Button.vue'

const props = withDefaults(defineProps<{ open: boolean; title: string; description: string; confirmText: string; requiresNewPassword?: boolean; busy?: boolean }>(), { requiresNewPassword: false, busy: false })
const emit = defineEmits<{ 'update:open': [value: boolean]; confirm: [credentials: { adminPassword: string; password?: string }] }>()
const adminPassword = ref('')
const password = ref('')
const error = ref('')

watch(() => props.open, (open) => { if (open) { adminPassword.value = ''; password.value = ''; error.value = '' } })

function submit() {
  error.value = ''
  if (!adminPassword.value) { error.value = '请输入当前管理员密码。'; return }
  if (props.requiresNewPassword && password.value.length < 8) { error.value = '新密码至少需要 8 个字符。'; return }
  emit('confirm', { adminPassword: adminPassword.value, ...(props.requiresNewPassword ? { password: password.value } : {}) })
}
</script>

<template>
  <AlertDialogRoot :open="open" @update:open="emit('update:open', $event)">
    <AlertDialogPortal>
      <AlertDialogOverlay class="confirm-overlay" />
      <AlertDialogContent class="confirm-dialog" @open-auto-focus="($event) => $event.preventDefault()">
        <AlertDialogTitle class="confirm-dialog-title">{{ title }}</AlertDialogTitle>
        <AlertDialogDescription class="confirm-dialog-description">{{ description }}</AlertDialogDescription>
        <form class="reauth-form" @submit.prevent="submit">
          <label for="reauth-password">当前管理员密码</label>
          <PasswordInput id="reauth-password" v-model="adminPassword" class="form-control" autocomplete="current-password" maxlength="72" required />
          <template v-if="requiresNewPassword">
            <label for="new-user-password">新账号密码</label>
            <PasswordInput id="new-user-password" v-model="password" class="form-control" autocomplete="new-password" minlength="8" maxlength="72" required />
          </template>
          <p v-if="error" class="field-error" role="alert">{{ error }}</p>
          <div class="confirm-dialog-actions">
            <AlertDialogCancel as-child><Button variant="outline" :disabled="busy" @click="emit('update:open', false)">取消</Button></AlertDialogCancel>
            <Button type="submit" :variant="requiresNewPassword ? 'default' : 'destructive'" :disabled="busy">{{ busy ? '正在提交…' : confirmText }}</Button>
          </div>
        </form>
      </AlertDialogContent>
    </AlertDialogPortal>
  </AlertDialogRoot>
</template>
