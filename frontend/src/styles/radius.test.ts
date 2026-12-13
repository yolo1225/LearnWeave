/// <reference types="node" />
import { readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import { expect, it } from 'vitest'

it('uses shared radius tokens for global styles and scoped Vue styles', () => {
  const tokens = readFileSync('src/styles/tokens.css', 'utf8')
  const names = new Set(Array.from(tokens.matchAll(/(--radius-[\w-]+)\s*:/g), match => match[1]))
  const violations: string[] = []
  for (const path of readdirSync('src', { recursive: true, encoding: 'utf8' })) {
    if (!/\.(css|vue)$/.test(path)) continue
    const source = readFileSync(join('src', path), 'utf8').replace(/\/\*[\s\S]*?\*\//g, '')
    const declarations = source.matchAll(/\bborder(?:-[\w-]+)?-radius\s*:\s*([^;}]+)/g)
    for (const [rule, value] of declarations) {
      const parts = value!.trim().split(/\s+/)
      if (!parts.every(part => {
        const token = /^var\((--radius-[\w-]+)\)$/.exec(part)?.[1]
        return token && names.has(token)
      })) violations.push(path + ' ' + rule)
    }
  }
  expect(violations).toEqual([])
})
