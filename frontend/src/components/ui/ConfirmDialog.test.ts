import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import ConfirmDialog from './ConfirmDialog.vue'

describe('ConfirmDialog', () => {
  it('exposes an accessible alert dialog and confirms the requested action', async () => {
    let target: string | null = 'collection-id'
    const confirmedTargets: Array<string | null> = []
    const wrapper = mount(ConfirmDialog, {
      attachTo: document.body,
      props: {
        open: true, title: '删除集合？', description: '来源资料不会被删除。', confirmText: '删除集合', destructive: true,
        onConfirm: () => { confirmedTargets.push(target) },
        'onUpdate:open': (open: boolean) => { if (!open) target = null },
      },
    })

    await wrapper.vm.$nextTick()
    const dialog = document.body.querySelector('[role="alertdialog"]')
    const confirmButton = dialog?.querySelector<HTMLButtonElement>('button.ui-button-destructive')
    expect(dialog).not.toBeNull()
    expect(confirmButton).not.toBeNull()
    confirmButton?.dispatchEvent(new MouseEvent('click', { bubbles: true }))
    await wrapper.vm.$nextTick()
    expect(wrapper.emitted('confirm')).toHaveLength(1)
    expect(confirmedTargets).toEqual(['collection-id'])
    expect(wrapper.emitted('update:open')).toEqual([[false]])
    wrapper.unmount()
  })
})
