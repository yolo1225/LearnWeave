<script setup lang="ts">
import { ref, useAttrs } from 'vue'
import { Eye, EyeOff } from 'lucide-vue-next'
import Input from './Input.vue'
defineOptions({ inheritAttrs: false })
const model = defineModel<string>()
const attrs = useAttrs()
const visible = ref(false)
</script>
<template>
  <span class="ui-password"><Input v-bind="attrs" v-model="model" :type="visible ? 'text' : 'password'" /><button type="button" class="ui-password-toggle" :disabled="attrs.disabled !== undefined && attrs.disabled !== false" :aria-label="visible ? '隐藏密码' : '显示密码'" :aria-pressed="visible" @click="visible = !visible"><component :is="visible ? EyeOff : Eye" :size="18" aria-hidden="true" /></button></span>
</template>
