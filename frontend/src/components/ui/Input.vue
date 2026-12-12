<script setup lang="ts">
import { computed, useAttrs } from 'vue'
import { FieldRoot, FieldControl } from 'reka-ui'
defineOptions({ inheritAttrs: false })
const [model, modifiers] = defineModel<string | number>()
const props = defineProps<{ value?: string | number }>()
const attrs = useAttrs()
let composing = false
const value = computed({
  get: () => props.value !== undefined ? props.value : model.value,
  set: (next) => {
    let result = modifiers.trim && typeof next === 'string' ? next.trim() : next
    if ((modifiers.number || attrs.type === 'number') && typeof result === 'string') {
      const number = Number.parseFloat(result)
      if (!Number.isNaN(number)) result = number
    }
    model.value = result
  },
})
function update(next: string) { if (!composing) value.value = next }
function finishComposition(event: CompositionEvent) {
  composing = false
  value.value = (event.target as HTMLInputElement).value
}
</script>
<template><FieldRoot as-child><FieldControl v-bind="attrs" :model-value="value" :type="String(attrs.type || 'text')" class="ui-input" @update:model-value="update" @compositionstart="composing = true" @compositionend="finishComposition" /></FieldRoot></template>
