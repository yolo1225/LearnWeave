<script setup lang="ts">
import { computed } from 'vue'
import { FieldRoot, FieldControl } from 'reka-ui'
import { SelectRoot, SelectTrigger, SelectValue, SelectIcon, SelectPortal, SelectContent, SelectViewport, SelectItem, SelectItemText, SelectItemIndicator, SelectScrollUpButton, SelectScrollDownButton } from 'reka-ui'
import { Check, ChevronDown, ChevronUp } from 'lucide-vue-next'
defineOptions({ inheritAttrs: false })
const props = defineProps<{ options: { value: string; label: string; disabled?: boolean }[]; disabled?: boolean; required?: boolean; name?: string; placeholder?: string }>()
const model = defineModel<string>()
const emit = defineEmits<{ change: [value: string] }>()
// Reka reserves empty string for clearing; index values keep an empty business filter selectable.
const selected = computed(() => { const index = props.options.findIndex(option => option.value === model.value); return index < 0 ? undefined : String(index) })
function update(value: unknown) {
  const option = props.options[Number(value)]
  if (!option) return
  model.value = option.value
  emit('change', option.value)
}
</script>
<template>
  <SelectRoot :model-value="selected" :disabled="disabled" :required="required" @update:model-value="update">
    <SelectTrigger v-bind="$attrs" class="ui-select-trigger" :disabled="disabled"><SelectValue :placeholder="placeholder || '请选择'">{{ options.find(option => option.value === model)?.label }}</SelectValue><SelectIcon><ChevronDown :size="16" aria-hidden="true" /></SelectIcon></SelectTrigger>
    <SelectPortal><SelectContent class="ui-select-content" position="popper" :side-offset="6"><SelectScrollUpButton class="ui-select-scroll"><ChevronUp :size="16" /></SelectScrollUpButton><SelectViewport class="ui-select-viewport"><SelectItem v-for="(option, index) in options" :key="option.value" :value="String(index)" :disabled="option.disabled" class="ui-select-item"><SelectItemText>{{ option.label }}</SelectItemText><SelectItemIndicator class="ui-select-check"><Check :size="16" /></SelectItemIndicator></SelectItem></SelectViewport><SelectScrollDownButton class="ui-select-scroll"><ChevronDown :size="16" /></SelectScrollDownButton></SelectContent></SelectPortal>
  </SelectRoot>
  <FieldRoot v-if="name" as-child><FieldControl type="hidden" :name="name" :model-value="model" :disabled="disabled" /></FieldRoot>
</template>
