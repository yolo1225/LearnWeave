<script setup lang="ts">
import { DialogRoot, DialogTrigger, DialogPortal, DialogOverlay, DialogContent, DialogTitle, DialogDescription, DialogClose } from 'reka-ui'
import { X } from 'lucide-vue-next'
defineProps<{ title: string; description: string; side?: 'right' }>()
const open = defineModel<boolean>('open', { default: false })
</script>
<template>
  <DialogRoot v-model:open="open">
    <DialogTrigger as-child><slot name="trigger" /></DialogTrigger>
    <DialogPortal>
      <DialogOverlay class="panel-overlay" />
      <DialogContent class="side-panel" :data-side="side">
        <div class="panel-heading"><DialogTitle>{{ title }}</DialogTitle><DialogClose class="icon-control" aria-label="关闭面板"><X /></DialogClose></div>
        <DialogDescription class="panel-description">{{ description }}</DialogDescription>
        <slot />
      </DialogContent>
    </DialogPortal>
  </DialogRoot>
</template>
