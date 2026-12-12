import { afterEach, describe, expect, it, vi } from 'vitest'
import { ApiError, request, write } from './client'

const originalFetch = globalThis.fetch
afterEach(() => { globalThis.fetch = originalFetch; document.cookie = 'csrf_token=; Max-Age=0; Path=/'; vi.restoreAllMocks() })

describe('Java API client', () => {
  it('uses private no-store requests and parses the shared response envelope', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(JSON.stringify({ requestId: 'req-1', data: [{ collectionId: 'c-1' }], error: null }), { status: 200 }))
    globalThis.fetch = fetchMock

    await expect(request('/collections')).resolves.toEqual([{ collectionId: 'c-1' }])
    expect(fetchMock).toHaveBeenCalledWith('/api/v1/collections', expect.objectContaining({ credentials: 'include', cache: 'no-store' }))
  })

  it('maps authorization and version conflicts to stable client errors', async () => {
    globalThis.fetch = vi.fn().mockResolvedValue(new Response(JSON.stringify({ data: null, error: { code: 'PDF_REVIEW_INCOMPLETE', message: 'internal text' } }), { status: 409 }))
    await expect(request('/sources/s')).rejects.toMatchObject({ status: 409, code: 'PDF_REVIEW_INCOMPLETE', message: '请先确认或跳过每一页，再发布解析修订。' })

    globalThis.fetch = vi.fn().mockResolvedValue(new Response(JSON.stringify({ data: null, error: { code: 'FORBIDDEN', message: 'internal text' } }), { status: 403 }))
    await expect(request('/admin/users')).rejects.toMatchObject({ status: 403, message: '当前账号无权执行此操作。' })
  })

  it('fetches a fresh CSRF token and sends it with the write request', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(new Response(JSON.stringify({ data: { csrfToken: 'csrf-test' }, error: null }), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ data: { collectionId: 'new-collection' }, error: null }), { status: 201 }))
    globalThis.fetch = fetchMock

    await expect(write('/collections', 'POST', { name: 'SQL' })).resolves.toEqual({ collectionId: 'new-collection' })
    expect(fetchMock.mock.calls[1][1]).toEqual(expect.objectContaining({ method: 'POST', headers: expect.objectContaining({ 'X-CSRF-Token': 'csrf-test' }), body: JSON.stringify({ name: 'SQL' }) }))
  })

  it('submits login and refresh with the existing CSRF cookie without authenticated bootstrap', async () => {
    document.cookie = 'csrf_token=session-bound-token; Path=/'
    const fetchMock = vi.fn().mockImplementation(() => Promise.resolve(new Response(JSON.stringify({ data: { refreshed: true }, error: null }), { status: 200 })))
    globalThis.fetch = fetchMock

    await write('/auth/refresh', 'POST')
    await write('/auth/login', 'POST', { username: 'learner', password: 'test-only' })

    expect(fetchMock.mock.calls.map(call => call[0])).toEqual(['/api/v1/auth/refresh', '/api/v1/auth/login'])
    for (const call of fetchMock.mock.calls) {
      expect(call[1]).toEqual(expect.objectContaining({ credentials: 'include', headers: expect.objectContaining({ 'X-CSRF-Token': 'session-bound-token' }) }))
    }
  })
  it('keeps a typed error for network failures', async () => {
    globalThis.fetch = vi.fn().mockRejectedValue(new TypeError('offline'))
    await expect(request('/collections')).rejects.toBeInstanceOf(ApiError)
  })
})
