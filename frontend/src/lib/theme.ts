import { ref } from 'vue'

export type ThemePreference = 'light' | 'dark' | 'system'
export const themeOptions: { value: ThemePreference; label: string }[] = [
  { value: 'light', label: '浅色' }, { value: 'dark', label: '深色' }, { value: 'system', label: '跟随系统' },
]
const storageKey = 'learnweave.theme'
const preference = ref<ThemePreference>('system')
const effective = ref<'light' | 'dark'>('light')
let media: MediaQueryList | undefined

function apply() {
  effective.value = preference.value === 'system' ? (media?.matches ? 'dark' : 'light') : preference.value
  document.documentElement.dataset.theme = effective.value
  document.documentElement.style.colorScheme = effective.value
  const chrome = document.querySelector<HTMLMetaElement>('meta[name="theme-color"]')
  if (chrome) chrome.content = getComputedStyle(document.documentElement).getPropertyValue('--canvas').trim()
}

export function initializeTheme() {
  media = window.matchMedia('(prefers-color-scheme: dark)')
  try {
    const stored = localStorage.getItem(storageKey)
    if (themeOptions.some((option) => option.value === stored)) preference.value = stored as ThemePreference
  } catch { /* Storage is optional; the preference remains usable in memory. */ }
  apply()
  media.addEventListener('change', apply)
}

export function useTheme() {
  function setPreference(value: ThemePreference) {
    preference.value = value
    apply()
    try { localStorage.setItem(storageKey, value) } catch { /* Keep this session's preference. */ }
  }
  return { preference, effective, setPreference }
}
