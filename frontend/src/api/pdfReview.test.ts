import { afterEach, describe, expect, it, vi } from 'vitest'
import { updatePdfReviewPage } from './sources'

afterEach(() => { vi.unstubAllGlobals() })

describe('PDF 页面校对保存', () => {
  it.each(['confirmed', 'skipped'] as const)('%s 携带 CSRF 和版本提交', async (status) => {
    const fetch = vi.fn()
      .mockResolvedValueOnce(new Response(JSON.stringify({ data: { csrfToken: 'csrf' }, error: null })))
      .mockResolvedValueOnce(new Response(JSON.stringify({ data: { reviewVersion: 4 }, error: null })))
    vi.stubGlobal('fetch', fetch)
    const edits = [{ blockId: 'block', text: 'edited' }]
    await expect(updatePdfReviewPage('source', 'version', 'job', 2, 3, status, edits))
      .resolves.toEqual({ reviewVersion: 4 })
    expect(fetch.mock.calls[0]![0]).toBe('/api/v1/auth/csrf')
    const [url, options] = fetch.mock.calls[1]!
    expect(url).toBe('/api/v1/sources/source/versions/version/processing-jobs/job/pdf-review/pages/2')
    expect(options).toMatchObject({ method: 'PUT', credentials: 'include',
      headers: expect.objectContaining({ 'X-CSRF-Token': 'csrf' }) })
    expect(JSON.parse(options.body)).toEqual({ expectedVersion: 3, reviewStatus: status, blockEdits: edits })
  })

  it('安全校验初始化失败时不提交校对', async () => {
    const fetch = vi.fn().mockResolvedValue(new Response(JSON.stringify({
      data: null, error: { code: 'SESSION_EXPIRED', message: '登录已过期' },
    }), { status: 401 }))
    vi.stubGlobal('fetch', fetch)
    await expect(updatePdfReviewPage('source', 'version', 'job', 1, 1, 'confirmed', []))
      .rejects.toMatchObject({ status: 401 })
    expect(fetch).toHaveBeenCalledTimes(1)
  })
})
