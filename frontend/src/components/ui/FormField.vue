<script setup lang="ts">
import { computed, ref } from 'vue'
import { AlertCircle } from 'lucide-vue-next'
const props = defineProps<{ id: string; label: string; hint?: string; error?: string }>()
const validationError = ref('')
const message = computed(() => props.error || validationError.value)
let touched = false
function validate(event: Event) {
  const control = event.target
  if (!(control instanceof HTMLInputElement || control instanceof HTMLTextAreaElement)) return
  if (control.disabled || control.readOnly) { validationError.value = ''; return }
  validationError.value = control.validity.valid ? '' : control.validationMessage
}
function blur(event: FocusEvent) { touched = true; validate(event) }
function input(event: Event) { if (touched) validate(event) }
function invalid(event: Event) { touched = true; validate(event) }
</script>
<template><div class="ui-form-field" :data-invalid="message ? '' : undefined" @focusout="blur" @input="input" @invalid.capture="invalid"><label :for="id" class="field-label">{{ label }}</label><slot :control="{ id, 'aria-invalid': message ? true : undefined, 'aria-describedby': [hint ? `${id}-hint` : '', message ? `${id}-error` : ''].filter(Boolean).join(' ') || undefined }" /><p v-if="hint" :id="`${id}-hint`" class="field-hint">{{ hint }}</p><p v-if="message" :id="`${id}-error`" class="field-error" role="alert"><AlertCircle :size="14" aria-hidden="true" />{{ message }}</p></div></template>
