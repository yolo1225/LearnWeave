import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError } from '../api/client'
vi.mock('../api/sources', () => ({
  prepareSourceUpload: vi.fn(), uploadSourceFile: vi.fn(), completeSourceUpload: vi.fn(),
  getUploadStatus: vi.fn(), cancelSourceUpload: vi.fn(), getProcessingStatus: vi.fn(), retryProcessing: vi.fn(),
}))
import * as api from '../api/sources'
import { addUploads, cancelUpload, clearUploadQueue, uploadQueue, friendlyError } from './uploadQueue'
const flush = async () => { for (let i = 0; i < 15; i++) await Promise.resolve() }
describe('上传队列边界', () => {
  beforeEach(() => { vi.clearAllMocks(); clearUploadQueue() })
  afterEach(clearUploadQueue)
  it('最多启动两个流水项，等待项取消不申请授权', async () => {
    vi.mocked(api.prepareSourceUpload).mockImplementation(() => new Promise(() => {}))
    addUploads([new File(['a'], 'a.md'), new File(['b'], 'b.md'), new File(['c'], 'c.md')], 'collection', '资料')
    expect(api.prepareSourceUpload).toHaveBeenCalledTimes(2)
    expect(uploadQueue.tasks[2].state).toBe('waiting')
    await cancelUpload(uploadQueue.tasks[2])
    expect(uploadQueue.tasks[2].state).toBe('cancelled')
    expect(api.cancelSourceUpload).not.toHaveBeenCalled()
  })
  it('传输进度来自字节事件；取消接口失败时不宣称释放名额', async () => {
    vi.mocked(api.prepareSourceUpload).mockResolvedValue({uploadId:'upload', expiresAt:'',confirmBy:'',upload:{method:'PUT',url:'https://example.test',headers:{}}})
    vi.mocked(api.uploadSourceFile).mockImplementation((_file,_grant,signal,progress) => new Promise((_resolve,reject) => {
      progress?.(1, 2)
      signal?.addEventListener('abort', () => reject(new DOMException('Aborted','AbortError')))
    }))
    vi.mocked(api.cancelSourceUpload).mockRejectedValue(new ApiError('内部异常',404))
    addUploads([new File(['ab'],'a.md')], 'collection', '资料')
    await flush()
    const task=uploadQueue.tasks[0]
    expect(task.loaded).toBe(1)
    expect(task.total).toBe(2)
    await cancelUpload(task)
    await flush()
    expect(task.state).toBe('cancelPending')
    expect(task.message).not.toContain('内部异常')
    expect(api.completeSourceUpload).not.toHaveBeenCalled()
  })
  it('429暂停领取后续项，异常正文不进入用户提示', async () => {
    vi.mocked(api.prepareSourceUpload).mockRejectedValue(new ApiError('秘密配置异常',429,'UPLOAD_LIMIT'))
    addUploads([new File(['a'],'a.md'),new File(['b'],'b.md'),new File(['c'],'c.md')],'collection','资料')
    await flush()
    expect(uploadQueue.paused).toBe(true)
    expect(uploadQueue.tasks[2].state).toBe('waiting')
    expect(friendlyError(new Error('AccessKey Secret'))).not.toContain('AccessKey')
  })
})
