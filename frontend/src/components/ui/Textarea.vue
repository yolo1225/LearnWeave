<script setup lang="ts">
import { computed, useAttrs } from 'vue'
import { FieldRoot, FieldControl } from 'reka-ui'
defineOptions({ inheritAttrs: false })
const model = defineModel<string>()
const props = defineProps<{ value?: string }>()
const attrs = useAttrs()
let composing = false
const value = computed({ get: () => props.value !== undefined ? props.value : model.value, set: (next) => { model.value = next } })
function update(next: string) { if (!composing) value.value = next }
function finishComposition(event: CompositionEvent) {
  composing = false
  value.value = (event.target as HTMLTextAreaElement).value
}
</script>
<template><FieldRoot as-child><FieldControl v-bind="attrs" as="textarea" :model-value="value" class="ui-textarea" @update:model-value="update" @compositionstart="composing = true" @compositionend="finishComposition" /></FieldRoot></template>
