<script setup lang="ts">
import { CheckboxRoot, CheckboxIndicator } from 'reka-ui'
import { Check } from 'lucide-vue-next'
const model = defineModel<boolean>({ default: false })
</script>
<template><CheckboxRoot v-model="model" class="ui-checkbox"><CheckboxIndicator><Check :size="14" :stroke-width="2.5" aria-hidden="true" /></CheckboxIndicator></CheckboxRoot></template>
