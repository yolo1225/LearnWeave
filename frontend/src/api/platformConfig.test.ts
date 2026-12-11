import { afterEach, describe, expect, it, vi } from 'vitest'
import { saveEmbeddingConfig, type EmbeddingConfig } from './platformConfig'

afterEach(() => { vi.unstubAllGlobals() })

describe('向量配置保存契约', () => {
  it('携带会话和 CSRF，空密钥沿用，运行状态不混入写请求', async () => {
    const fetch = vi.fn()
      .mockResolvedValueOnce(new Response(JSON.stringify({ data: { csrfToken: 'csrf' }, error: null })))
      .mockResolvedValueOnce(new Response(JSON.stringify({ data: { model: 'example' }, error: null })))
    vi.stubGlobal('fetch', fetch)
    const value = { version: 'version', model: 'example', dimensions: 1024, batchSize: 10,
      maxInputTokens: 2048, externalProcessingAllowed: false, activeModel: 'old',
      restartRequired: true } as EmbeddingConfig
    await saveEmbeddingConfig(value, '')
    const [url, options] = fetch.mock.calls[1]!
    expect(url).toBe('/api/v1/admin/embedding-config')
    expect(options).toMatchObject({ method: 'PUT', credentials: 'include', cache: 'no-store',
      headers: expect.objectContaining({ 'X-CSRF-Token': 'csrf' }) })
    expect(JSON.parse(options.body)).toEqual({ expectedVersion: 'version', model: 'example',
      dimensions: 1024, batchSize: 10, maxInputTokens: 2048,
      externalProcessingAllowed: false, apiKey: null })
  })
})
