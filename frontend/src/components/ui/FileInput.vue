<script setup lang="ts">
import { FieldRoot, FieldControl } from 'reka-ui'
defineOptions({ inheritAttrs: false })
</script>
<template><FieldRoot as-child><FieldControl v-bind="$attrs" type="file" /></FieldRoot></template>
