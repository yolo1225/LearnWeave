import { afterEach, describe, expect, it, vi } from 'vitest'
import { deleteCollection, prepareUpload } from './content'

const originalFetch = globalThis.fetch
afterEach(() => { globalThis.fetch = originalFetch; vi.restoreAllMocks() })

describe('content API contracts', () => {
  it('sends the collection version expected by DELETE', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(new Response(JSON.stringify({ data: { csrfToken: 'csrf-test' }, error: null }), { status: 200 }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }))
    globalThis.fetch = fetchMock

    await expect(deleteCollection('collection-id', 7)).resolves.toBeUndefined()
    expect(fetchMock.mock.calls[1][0]).toBe('/api/v1/collections/collection-id?expectedVersion=7')
    expect(fetchMock.mock.calls[1][1]).toEqual(expect.objectContaining({ method: 'DELETE' }))
  })

  it('requests external processing consent only for PDF uploads', async () => {
    const csrf = () => new Response(JSON.stringify({ data: { csrfToken: 'csrf-test' }, error: null }), { status: 200 })
    const prepared = () => new Response(JSON.stringify({ data: { uploadId: 'u', expiresAt: '', confirmBy: '', upload: { method: 'PUT', url: 'https://storage.invalid', headers: {} } }, error: null }), { status: 201 })
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(prepared()).mockResolvedValueOnce(csrf()).mockResolvedValueOnce(prepared())
    globalThis.fetch = fetchMock

    await prepareUpload('collection-id', new File(['plain text'], 'notes.txt'), 'key-text')
    const textBody = JSON.parse(String(fetchMock.mock.calls[1][1]?.body))
    expect(textBody.externalProcessingConsent).toBe(false)

    await prepareUpload('collection-id', new File(['pdf'], 'notes.PDF'), 'key-pdf')
    const pdfBody = JSON.parse(String(fetchMock.mock.calls[3][1]?.body))
    expect(pdfBody.externalProcessingConsent).toBe(true)
  })
})
