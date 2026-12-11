import { reactive, watch } from 'vue'
import { ApiError } from '../api/client'
import { cancelSourceUpload, completeSourceUpload, getProcessingStatus, getUploadStatus, prepareSourceUpload, retryProcessing, uploadSourceFile, type PublishedSource } from '../api/sources'

type State = 'waiting' | 'preparing' | 'uploading' | 'confirming' | 'processing' | 'success' | 'failed' | 'cancelling' | 'cancelPending' | 'cancelled'
export interface UploadTask {
  id: string; collectionId: string; collectionName: string; file: File; key: string
  state: State; loaded: number; total: number | null; message: string
  uploadId?: string; result?: PublishedSource; attempted: boolean; transferred: boolean
  cancelRequested: boolean; controller?: AbortController; busy: boolean; retryable?: boolean
  externalProcessingConsent: boolean
}
export const uploadQueue = reactive({ tasks: [] as UploadTask[], paused: false, revision: 0 })
// 客户端传输并发初值；服务端配额仍独立校验。
const MAX_CONCURRENT_UPLOADS = 2
let generation = 0
const timers = new Map<string, ReturnType<typeof setTimeout>>()
export function friendlyError(error: unknown) {
  if (error instanceof ApiError) {
    if (error.status === 401) return '登录已失效，请重新登录。'
    if (error.status === 429) return '当前上传任务较多，请等待已有任务结束后继续。'
    if (error.code === 'STORAGE_QUOTA_EXCEEDED') return '资料空间不足，请清理资料后重试。'
    if (error.code === 'UPLOAD_EXPIRED' || error.status === 410) return '本次上传已过期，请重新选择文件。'
    if (error.code === 'DELETE_IMPACT_CHANGED') return '资料关联已变化，请重新打开删除预览。'
  }
  return '操作暂时未完成，请稍后重试。'
}
export function addUploads(files: File[], collectionId: string, collectionName: string, externalProcessingConsent = false) {
  for (const file of files) uploadQueue.tasks.push({ id: crypto.randomUUID(), collectionId, collectionName, file,
    key: crypto.randomUUID(), state: 'waiting', loaded: 0, total: file.size, message: '', attempted: false,
    transferred: false, cancelRequested: false, busy: false,
    externalProcessingConsent: /\.pdf$/i.test(file.name) && externalProcessingConsent })
  pump()
}
function pump() {
  if (uploadQueue.paused) return
  let slots = uploadQueue.tasks.filter(t => t.busy).length
  for (const task of uploadQueue.tasks) {
    if (slots >= MAX_CONCURRENT_UPLOADS) break
    if (task.state === 'waiting') { slots++; void run(task) }
  }
}
function publish(task: UploadTask, result: PublishedSource) {
  task.result = result; task.state = 'processing'; task.message = '上传完成，正在处理资料'; task.loaded = task.file.size
  uploadQueue.revision++
  void poll(task, generation)
}
async function poll(task: UploadTask, epoch: number) {
  if (!task.result || epoch !== generation) return
  try {
    const status = await getProcessingStatus(task.result)
    if (epoch !== generation) return
    task.message = ''
    if (status.state === 'succeeded') { task.state = 'success'; uploadQueue.revision++; return }
    if (['failed', 'cancelled'].includes(status.state)) {
      task.state = 'failed'; task.retryable = status.retryable; task.message = '资料处理未完成，原文件已保留。'; return
    }
  } catch { if (epoch !== generation) return; task.message = '暂时无法获取处理状态，将稍后更新。' }
  timers.set(task.id, setTimeout(() => { void poll(task, epoch) }, 5000))
}
async function cancelOnServer(task: UploadTask, epoch: number) {
  task.state = 'cancelling'
  try {
    if (!task.uploadId) {
      // 授权响应丢失时重放原命令，找回登记后再取消，不能另开登记。
      const grant = await prepareSourceUpload(task.collectionId, task.file, task.key, task.externalProcessingConsent)
      if (epoch !== generation) return
      task.uploadId = grant.uploadId
    }
    const result = await cancelSourceUpload(task.collectionId, task.uploadId)
    if (epoch !== generation) return
    if (result.state === 'cancelled' && result.slotReleased === true) {
      task.state = 'cancelled'; task.message = '已取消，文件清理由后台完成。'
    } else if (result.result) publish(task, result.result)
    else { task.state = 'cancelPending'; task.message = '已停止传输，取消尚未确认，请稍后重试取消。' }
  } catch {
    if (epoch !== generation) return
    // 不把客户端中止等同于后端释放名额。
    task.state = 'cancelPending'; task.message = '已停止传输，取消尚未确认，请稍后重试取消。'
  }
}
async function run(task: UploadTask) {
  const epoch = generation
  task.busy = true; task.message = ''
  try {
    if (task.uploadId && task.attempted) {
      task.state = 'confirming'
      const status = await getUploadStatus(task.collectionId, task.uploadId)
      if (epoch !== generation) return
      if (status.result) { publish(task, status.result); return }
      if (task.cancelRequested) { await cancelOnServer(task, epoch); return }
      if (['cancelled','cleaning','cleaned'].includes(status.state)) throw new Error('closed')
      if (!task.transferred) {
        try { const result = await completeSourceUpload(task.collectionId, task.uploadId); if (epoch === generation) publish(task, result); return }
        catch (error) { if (!(error instanceof ApiError && error.code === 'UPLOAD_NOT_READY')) throw error }
      }
    }
    if (!task.transferred) {
      task.state = 'preparing'
      const grant = await prepareSourceUpload(task.collectionId, task.file, task.key, task.externalProcessingConsent)
      if (epoch !== generation) return
      task.uploadId = grant.uploadId
      if (task.cancelRequested) { await cancelOnServer(task, epoch); return }
      task.state = 'uploading'; task.attempted = true
      const controller = new AbortController(); task.controller = controller
      await uploadSourceFile(task.file, grant.upload, controller.signal, (loaded, total) => {
        if (epoch === generation) { task.loaded = loaded; task.total = total }
      })
      task.transferred = true
    }
    if (epoch !== generation) return
    if (task.cancelRequested) { await cancelOnServer(task, epoch); return }
    task.state = 'confirming'
    const result = await completeSourceUpload(task.collectionId, task.uploadId!)
    if (epoch === generation) publish(task, result)
  } catch (error) {
    if (epoch !== generation) return
    if (task.cancelRequested) await cancelOnServer(task, epoch)
    else {
      task.state = 'failed'; task.message = friendlyError(error)
      if (error instanceof ApiError && error.status === 429) uploadQueue.paused = true
      // OSS明确拒绝写入时结束登记；未知网络结果仍保留原命令供查询恢复。
      if (error instanceof ApiError && error.code === 'UPLOAD_REJECTED' && task.uploadId) {
        task.cancelRequested = true
        await cancelOnServer(task, epoch)
        if ((task.state as State) === 'cancelled') task.message = '上传未成功，已取消本次任务，可重新尝试。'
      }
    }
  } finally {
    task.controller = undefined; task.busy = false
    if (epoch === generation) pump()
  }
}
export async function cancelUpload(task: UploadTask) {
  if (task.state === 'waiting' && !task.uploadId && !task.attempted) { task.state = 'cancelled'; pump(); return }
  task.cancelRequested = true
  if (task.busy) { task.state = 'cancelling'; task.controller?.abort(); return }
  task.busy = true
  await cancelOnServer(task, generation)
  task.busy = false; pump()
}
export async function retryUpload(task: UploadTask) {
  if (task.busy) return
  if (!task.file.size && !task.result) { task.message = '请重新选择本地文件；也可取消原上传任务。'; return }
  if (task.result) {
    task.busy = true
    try {
      const result = await retryProcessing(task.result)
      task.result.processing.jobId = result.jobId; task.state = 'processing'; task.message = ''
      void poll(task, generation)
    } catch (error) { task.message = friendlyError(error) }
    finally { task.busy = false }
    return
  }
  if (task.state === 'cancelled') {
    task.key = crypto.randomUUID(); task.uploadId = undefined; task.attempted = false; task.transferred = false
  }
  task.cancelRequested = false; task.state = 'waiting'; task.loaded = 0
  uploadQueue.paused = false; pump()
}
export function resumeUploads() { uploadQueue.paused = false; pump() }
export function clearUploadQueue() {
  try { if (storageKey) sessionStorage.removeItem(storageKey) } catch { /* 存储被禁用。 */ }
  storageKey = ''
  generation++
  for (const timer of timers.values()) clearTimeout(timer)
  timers.clear()
  for (const task of uploadQueue.tasks) task.controller?.abort()
  uploadQueue.tasks = []; uploadQueue.paused = false
}

// 仅按账号保存恢复所需公开ID，不保存File、文件名、签名地址或凭据。
let storageKey = ''
watch(() => uploadQueue.tasks.map(task => ({ collectionId: task.collectionId, uploadId: task.uploadId,
  key: task.key, result: task.result ? { ...task.result, processing: { jobId: task.result.processing.jobId, statusUrl: '' } } : undefined,
  cancelRequested: task.cancelRequested, state: task.state })), (rows) => {
  if (!storageKey) return
  try { sessionStorage.setItem(storageKey, JSON.stringify(rows.filter(row => row.uploadId && !['success','cancelled'].includes(row.state)))) } catch { /* 存储不可用不影响当前上传。 */ }
}, { deep: true })
export async function restoreUploadQueue(userId: string) {
  storageKey = `learnweave:uploads:${userId}`
  if (uploadQueue.tasks.length) return
  try {
    const rows: unknown = JSON.parse(sessionStorage.getItem(storageKey) ?? '[]')
    if (!Array.isArray(rows)) return
    const epoch = generation
    for (const row of rows.slice(0, 30)) {
      if (!row || typeof row.collectionId !== 'string' || typeof row.uploadId !== 'string' || typeof row.key !== 'string') continue
      const task: UploadTask = reactive({ id: crypto.randomUUID(), collectionId: row.collectionId, collectionName: '已保存的上传',
        file: new File([], '刷新前的上传任务'), key: row.key, uploadId: row.uploadId,
        state: 'confirming', loaded: 0, total: null, message: '正在恢复任务状态…', attempted: true,
        transferred: false, cancelRequested: row.cancelRequested === true, busy: false,
        externalProcessingConsent: false })
      uploadQueue.tasks.push(task)
      try {
        const status = await getUploadStatus(task.collectionId, task.uploadId!)
        if (epoch !== generation) return
        if (status.result) publish(task, status.result)
        else if (status.state === 'cancelled' && status.slotReleased) task.state = 'cancelled'
        else { task.state = 'failed'; task.message = '本地传输已中断，请重新选择文件；可先取消此任务。' }
      } catch { if (epoch !== generation) return; task.state = 'failed'; task.message = '暂时无法恢复上传状态，请稍后取消或重新查询。' }
    }
  } catch { /* 无有效恢复记录时保留空队列。 */ }
}
