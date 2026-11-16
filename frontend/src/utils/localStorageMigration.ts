export function readMigratedStorageValue(key: string, legacyKey: string): string | null {
  try {
    const current = localStorage.getItem(key)
    if (current !== null) return current
  } catch {
    return null
  }

  let legacy: string | null
  try {
    legacy = localStorage.getItem(legacyKey)
  } catch {
    return null
  }
  if (legacy === null) return null

  try {
    localStorage.setItem(key, legacy)
    localStorage.removeItem(legacyKey)
  } catch {
    // Keep using the legacy value for this read when storage is read-only.
  }
  return legacy
}
