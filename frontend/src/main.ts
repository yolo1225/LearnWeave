import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import router from './router'
import './styles/tokens.css'
import './styles/app.css'
import './styles/workspace.css'
import './styles/public.css'
import './styles/forms.css'
import './styles/interactions.css'
import './styles/sections.css'
import { initializeTheme } from './lib/theme'

initializeTheme()
createApp(App).use(createPinia()).use(router).mount('#app')
