import { afterEach, describe, expect, it, vi } from 'vitest'

import { readMigratedStorageValue } from './localStorageMigration'

const storage = new Map<string, string>()

vi.stubGlobal('localStorage', {
  getItem: (key: string) => storage.get(key) ?? null,
  setItem: (key: string, value: string) => storage.set(key, value),
  removeItem: (key: string) => storage.delete(key),
})

afterEach(() => storage.clear())

describe('local storage namespace migration', () => {
  it('moves an existing value to the new key', () => {
    storage.set('cognivia:dark-mode', 'true')

    expect(readMigratedStorageValue('learnweave:dark-mode', 'cognivia:dark-mode')).toBe('true')
    expect(storage.get('learnweave:dark-mode')).toBe('true')
    expect(storage.has('cognivia:dark-mode')).toBe(false)
  })

  it('prefers the new key when both namespaces exist', () => {
    storage.set('learnweave:dark-mode', 'false')
    storage.set('cognivia:dark-mode', 'true')

    expect(readMigratedStorageValue('learnweave:dark-mode', 'cognivia:dark-mode')).toBe('false')
    expect(storage.get('cognivia:dark-mode')).toBe('true')
  })
})
