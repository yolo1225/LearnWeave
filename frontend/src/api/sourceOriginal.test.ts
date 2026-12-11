import { afterEach, describe, expect, it, vi } from 'vitest'
import { readSourceOriginal } from './sources'

afterEach(() => { vi.unstubAllGlobals() })

describe('PDF 原件读取边界', () => {
  it('使用会话且不缓存私有原件，并检查真实字节数量', async () => {
    const fetch = vi.fn().mockResolvedValue(new Response(new Uint8Array([37, 80, 68, 70]), {
      headers: { 'Content-Type': 'application/pdf' },
    }))
    vi.stubGlobal('fetch', fetch)
    expect(await readSourceOriginal('source', 'version', 4)).toEqual(new Uint8Array([37, 80, 68, 70]))
    expect(fetch).toHaveBeenCalledWith('/api/v1/sources/source/versions/version/original', expect.objectContaining({
      credentials: 'include', cache: 'no-store',
    }))
  })

  it('拒绝超出来源快照大小的数据，避免无界 arrayBuffer', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(new Uint8Array(5), {
      headers: { 'Content-Type': 'application/pdf' },
    })))
    await expect(readSourceOriginal('source', 'version', 4)).rejects.toMatchObject({ code: 'SOURCE_SIZE_MISMATCH' })
  })

  it('不把截断文件或 HTML 错误页交给 PDF 渲染器', async () => {
    const fetch = vi.fn()
      .mockResolvedValueOnce(new Response(new Uint8Array(3), { headers: { 'Content-Type': 'application/pdf' } }))
      .mockResolvedValueOnce(new Response('<html>error</html>', { headers: { 'Content-Type': 'text/html' } }))
    vi.stubGlobal('fetch', fetch)
    await expect(readSourceOriginal('source', 'version', 4)).rejects.toMatchObject({ code: 'SOURCE_SIZE_MISMATCH' })
    await expect(readSourceOriginal('source', 'version', 4)).rejects.toMatchObject({ code: 'INVALID_SOURCE_MEDIA_TYPE' })
  })
})
