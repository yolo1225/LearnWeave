<script setup lang="ts">
import { AlertDialogAction, AlertDialogCancel, AlertDialogContent, AlertDialogDescription, AlertDialogOverlay, AlertDialogPortal, AlertDialogRoot, AlertDialogTitle } from 'reka-ui'
import Button from './Button.vue'

withDefaults(defineProps<{ open: boolean; title: string; description: string; confirmText?: string; destructive?: boolean }>(), { confirmText: '确认', destructive: false })
const emit = defineEmits<{ 'update:open': [value: boolean]; confirm: [] }>()
</script>

<template>
  <AlertDialogRoot :open="open" @update:open="emit('update:open', $event)">
    <AlertDialogPortal>
      <AlertDialogOverlay class="confirm-overlay" />
      <AlertDialogContent class="confirm-dialog">
        <AlertDialogTitle class="confirm-dialog-title">{{ title }}</AlertDialogTitle>
        <AlertDialogDescription class="confirm-dialog-description">{{ description }}</AlertDialogDescription>
        <div class="confirm-dialog-actions">
          <AlertDialogCancel as-child><Button variant="outline" @click="emit('update:open', false)">取消</Button></AlertDialogCancel>
          <AlertDialogAction as-child><Button :variant="destructive ? 'destructive' : 'default'" @click="emit('confirm')">{{ confirmText }}</Button></AlertDialogAction>
        </div>
      </AlertDialogContent>
    </AlertDialogPortal>
  </AlertDialogRoot>
</template>
