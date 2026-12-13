<script setup lang="ts">
import { computed } from 'vue'
import { Moon, Sun } from 'lucide-vue-next'
import { useTheme } from '../../lib/theme'

const { effective, setPreference } = useTheme()
const label = computed(() => effective.value === 'dark' ? '切换到浅色' : '切换到深色')
</script>

<template>
  <button type="button" class="icon-control" :title="label" :aria-label="label" @click="setPreference(effective === 'dark' ? 'light' : 'dark')">
    <Sun v-if="effective === 'dark'" /><Moon v-else />
  </button>
</template>
