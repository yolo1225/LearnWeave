<script setup lang="ts">
import { themeOptions, useTheme, type ThemePreference } from '../../lib/theme'
const { preference, effective, setPreference } = useTheme()
</script>
<template>
  <label class="theme-select">外观
    <select :value="preference" @change="setPreference(($event.target as HTMLSelectElement).value as ThemePreference)">
      <option v-for="option in themeOptions" :key="option.value" :value="option.value">{{ option.label }}</option>
    </select>
    <span class="sr-only">当前生效：{{ effective === 'dark' ? '深色' : '浅色' }}</span>
  </label>
</template>
