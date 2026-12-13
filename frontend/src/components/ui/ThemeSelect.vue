<script setup lang="ts">
import { Monitor, Moon, Sun } from 'lucide-vue-next'
import { themeOptions, useTheme } from '../../lib/theme'
const { preference, effective, setPreference } = useTheme()
const icons = { light: Sun, dark: Moon, system: Monitor }
</script>
<template>
  <div class="theme-switch" role="group" aria-label="外观" :style="{ '--theme-index': themeOptions.findIndex(option => option.value === preference) }">
    <span class="theme-switch-indicator" aria-hidden="true" />
    <button
      v-for="option in themeOptions" :key="option.value" type="button" class="theme-switch-button"
      :aria-label="option.label" :title="option.label" :aria-pressed="preference === option.value"
      @click="setPreference(option.value)"
    >
      <component :is="icons[option.value]" :size="20" :stroke-width="1.75" aria-hidden="true" />
    </button>
    <span class="sr-only">当前生效：{{ effective === 'dark' ? '深色' : '浅色' }}</span>
  </div>
</template>

<style scoped>
.theme-switch {
  position: relative;
  display: inline-flex;
  flex-shrink: 0;
  isolation: isolate;
  padding: var(--space-1);
  border: 1px solid var(--line);
  border-radius: var(--radius-container);
  background: var(--surface-muted);
}
.theme-switch-indicator {
  position: absolute;
  top: var(--space-1);
  left: var(--space-1);
  width: var(--control-size);
  height: var(--control-size);
  border-radius: var(--radius-control);
  background: var(--selected-bg);
  transform: translateX(calc(var(--theme-index) * 100%));
  transition: transform var(--motion-panel);
  pointer-events: none;
}
.theme-switch-button {
  position: relative;
  display: grid;
  place-items: center;
  width: var(--control-size);
  height: var(--control-size);
  padding: 0;
  border: 0;
  border-radius: var(--radius-control);
  background: transparent;
  color: var(--muted);
  cursor: pointer;
  transition: color var(--motion-fast);
}
.theme-switch-button:hover { color: var(--ink); }
.theme-switch-button[aria-pressed='true'] { color: var(--selected-ink); }
.theme-switch-button:focus-visible { outline: 2px solid var(--focus-ring); outline-offset: 2px; }
</style>
