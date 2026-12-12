import { describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import Input from './Input.vue'
import Textarea from './Textarea.vue'
import PasswordInput from './PasswordInput.vue'
import Select from './Select.vue'
import Switch from './Switch.vue'
import FormField from './FormField.vue'

describe('shared form controls', () => {
  it('associates errors on blur and clears them after a valid edit', async () => {
    const wrapper = mount({ components: { FormField, Input }, template: '<FormField id="name" label="名称" hint="请输入名称" v-slot="{ control }"><Input v-bind="control" required /></FormField>' })
    const input = wrapper.get('input')
    await input.trigger('focusout')
    expect(input.attributes('aria-invalid')).toBe('true')
    expect(input.attributes('aria-describedby')).toContain('name-error')
    expect(wrapper.get('[role="alert"]').text()).not.toBe('')
    await input.setValue('有效名称')
    expect(wrapper.find('[role="alert"]').exists()).toBe(false)
    expect(input.attributes('aria-invalid')).toBeUndefined()
    expect(input.attributes('aria-describedby')).toContain('name-hint')
  })
  it('preserves numeric and trim model semantics and empty numeric input', async () => {
    const numeric = mount(Input, { props: { type: 'number', modelValue: 2, modelModifiers: { number: true } } })
    await numeric.get('input').setValue('42')
    expect(numeric.emitted('update:modelValue')?.[0]).toEqual([42])
    await numeric.get('input').setValue('')
    expect(numeric.emitted('update:modelValue')?.[1]).toEqual([''])
    const trimmed = mount(Input, { props: { modelValue: '', modelModifiers: { trim: true } } })
    await trimmed.get('input').setValue('  name  ')
    expect(trimmed.emitted('update:modelValue')?.[0]).toEqual(['name'])
  })
  it('defers Chinese composition updates until composition finishes', async () => {
    const wrapper = mount(Textarea, { props: { modelValue: '' } })
    const input = wrapper.get('textarea')
    await input.trigger('compositionstart')
    input.element.value = '学习'
    await input.trigger('input')
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
    await input.trigger('compositionend')
    expect(wrapper.emitted('update:modelValue')?.[0]).toEqual(['学习'])
  })
  it('forwards controlled PDF edits and accepts a new source value', async () => {
    const wrapper = mount(Input, { props: { value: 'first' } })
    await wrapper.get('input').setValue('edited')
    expect(wrapper.emitted('input')).toHaveLength(1)
    await wrapper.setProps({ value: 'second page' })
    expect(wrapper.get('input').element.value).toBe('second page')
  })
  it('reveals a password without changing its value or form submission', async () => {
    const wrapper = mount(PasswordInput, { props: { modelValue: 'secret', id: 'password', autocomplete: 'current-password' } })
    await wrapper.get('button').trigger('click')
    expect(wrapper.get('input').attributes('type')).toBe('text')
    expect(wrapper.get('input').element.value).toBe('secret')
    expect(wrapper.get('input').attributes('id')).toBe('password')
    expect(wrapper.get('button').attributes('type')).toBe('button')
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
  })
  it('maps the empty business filter to an actual selected item', () => {
    const wrapper = mount(Select, { props: { modelValue: '', options: [{ value: '', label: '全部状态' }, { value: 'active', label: '启用' }] } })
    expect(wrapper.get('[role="combobox"]').text()).toContain('全部状态')
    wrapper.unmount()
  })
  it('does not toggle a disabled switch', async () => {
    const wrapper = mount(Switch, { props: { modelValue: false }, attrs: { disabled: true } })
    await wrapper.get('button').trigger('click')
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
    wrapper.unmount()
  })
})
