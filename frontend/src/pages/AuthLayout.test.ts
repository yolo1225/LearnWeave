import { afterEach, expect, it } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { createPinia } from 'pinia'
import App from '../App.vue'
import router from '../router'
import { useAuthStore } from '../stores/auth'

let wrapper: ReturnType<typeof mount> | undefined
afterEach(() => wrapper?.unmount())

it('preserves the illustration and its selected concept when switching identity forms', async () => {
  const pinia = createPinia()
  useAuthStore(pinia).loaded = true
  await router.push('/login')
  wrapper = mount(App, { global: { plugins: [pinia, router] } })
  await flushPromises()
  const story = wrapper.get('.auth-story').element
  const controls = wrapper.findAll('.visual-controls button')
  await controls[1]!.trigger('click')
  const card = wrapper.get('.visual-card').element
  for (const path of ['/register', '/login']) {
    await router.push(path)
    await flushPromises()
    expect(wrapper.get('.auth-story').element).toBe(story)
    expect(wrapper.get('.visual-card').element).toBe(card)
    expect(wrapper.findAll('.visual-controls button')[1]!.attributes('aria-pressed')).toBe('true')
    expect(wrapper.find('#displayName').exists()).toBe(path === '/register')
  }
})
