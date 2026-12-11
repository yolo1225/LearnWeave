import { ApiError, apiDelete, apiPatch, apiPost, apiRequest, fetchCsrfToken } from './client'

export interface SourceSummary {
  sourceId: string
  title: string
  kind: string
  mediaType: string
  format: string
  byteSize: number
  createdAt: string
  originalAvailable: boolean | null
  storageCheckedAt: string | null
  readable: boolean
  searchable: boolean
  planningEligible: boolean
  isCurrentVersion: boolean
}

export interface CollectionSource {
  kind: string
  linkId: string
  source: SourceSummary
  linkedAt: string
  selectedVersionId: string
  linkVersion: number
}

export interface CollectionDetail {
  collectionId: string
  name: string
  state: string
  version: number
  sourceCount: number
  createdAt: string
  updatedAt: string
}

export interface SourceProcessingStatus {
  jobId: string
  state: string
  attempt: number
  failureCode: string | null
  retryable: boolean
  resultId: string | null
  updatedAt: string
}

export interface SourceDetail {
  source: SourceSummary
  sourceVersionId: string
  activeParsingRevisionId: string | null
  processing: SourceProcessingStatus | null
  indexing: string | null
  indexBuild?: SourceIndexStatus | null
}

export interface SourceText {
  sourceId: string
  sourceVersionId: string
  parsingRevisionId: string
  text: string
  blocks?: { block_id: string; kind: string; body: string; locator_json: string; payload_json: string }[]
}

export interface SourcePage {
  items: CollectionSource[]
  nextCursor: string | null
}

export interface SourceCapabilities {
  configVersion: number
  formats: string[]
  pdfMaxFileBytes: number
  textMaxFileBytes: number
}

export function getSourceCapabilities() {
  return apiRequest<SourceCapabilities>('/source-capabilities')
}

export interface UploadGrant {
  method: string
  url: string
  headers: Record<string, string>
}

export interface PreparedUpload {
  uploadId: string
  expiresAt: string
  confirmBy: string
  upload: UploadGrant
}

export interface PublishedSource {
  sourceId: string
  sourceVersionId: string
  reused: boolean
  processing: { jobId: string; statusUrl: string }
}

export interface SourceDeletionImpact {
  sourceId: string
  impactVersion: string
  collectionIds: string[]
  processingJobs: number
  parsingRevisions: number
  sharedOriginal: boolean
  unavailableScopes: string[]
}

export interface SourceDeletionStatus {
  deletionId: string
  sourceId: string
  state: 'queued' | 'running' | 'succeeded' | 'blocked' | string
  stage: string
  attempt: number
  failureCode: string | null
  requestedAt: string
  updatedAt: string
}

const collectionPath = (collectionId: string) => `/collections/${encodeURIComponent(collectionId)}`
const sourcePath = (sourceId: string) => `/sources/${encodeURIComponent(sourceId)}`

export function getCollectionDetail(collectionId: string) {
  return apiRequest<CollectionDetail>(`${collectionPath(collectionId)}`)
}

export function renameCollection(collectionId: string, name: string, expectedVersion: number) {
  return apiPatch<CollectionDetail>(`${collectionPath(collectionId)}`, { name, expectedVersion })
}

export function deleteCollection(collectionId: string, expectedVersion: number) {
  return apiDelete(`${collectionPath(collectionId)}?expectedVersion=${encodeURIComponent(expectedVersion)}`)
}

export function listCollectionSources(collectionId: string, cursor?: string) {
  const query = new URLSearchParams({ limit: '20' })
  if (cursor) query.set('cursor', cursor)
  return apiRequest<SourcePage>(`${collectionPath(collectionId)}/sources?${query.toString()}`)
}

export function prepareSourceUpload(collectionId: string, file: File, idempotencyKey: string,
  externalProcessingConsent = false) {
  return apiPost<PreparedUpload>(`${collectionPath(collectionId)}/source-uploads`, {
    fileName: file.name,
    byteSize: file.size,
    externalProcessingConsent,
  }, { 'Idempotency-Key': idempotencyKey })
}

/** 传输只发送签发的请求头；错误正文不进入用户界面。 */
export function uploadSourceFile(file: File, grant: UploadGrant, signal?: AbortSignal,
  onProgress?: (loaded: number, total: number | null) => void): Promise<void> {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest()
    const cleanup = () => signal?.removeEventListener('abort', abort)
    const abort = () => xhr.abort()
    if (signal?.aborted) { reject(new DOMException('Aborted', 'AbortError')); return }
    xhr.open(grant.method, grant.url)
    xhr.timeout = 300_000
    for (const [name, value] of Object.entries(grant.headers)) xhr.setRequestHeader(name, value)
    xhr.upload.onprogress = (event) => onProgress?.(event.loaded, event.lengthComputable ? event.total : null)
    xhr.onload = () => {
      cleanup()
      if (xhr.status >= 200 && xhr.status < 300) resolve()
      else reject(new ApiError('文件暂时无法上传，请稍后重试。', xhr.status, 'UPLOAD_REJECTED'))
    }
    xhr.onerror = xhr.ontimeout = () => { cleanup(); reject(new Error('文件暂时无法上传，请稍后重试。')) }
    xhr.onabort = () => { cleanup(); reject(new DOMException('Aborted', 'AbortError')) }
    signal?.addEventListener('abort', abort, { once: true })
    xhr.send(file)
  })
}

export interface UploadStatus {
  state: string
  result: PublishedSource | null
  slotReleased?: boolean
  cleanupState?: string
}
export function getUploadStatus(collectionId: string, uploadId: string) {
  return apiRequest<UploadStatus>(`${collectionPath(collectionId)}/source-uploads/${encodeURIComponent(uploadId)}`)
}
/** 拟议取消接口：只有服务端确认终态和释放名额，才能显示已取消。 */
export function cancelSourceUpload(collectionId: string, uploadId: string) {
  return apiPost<UploadStatus>(`${collectionPath(collectionId)}/source-uploads/${encodeURIComponent(uploadId)}/cancel`, {})
}
export function getProcessingStatus(result: PublishedSource) {
  return apiRequest<{ state: string; retryable: boolean }>(`${sourcePath(result.sourceId)}/versions/${encodeURIComponent(result.sourceVersionId)}/processing-jobs/${encodeURIComponent(result.processing.jobId)}`)
}

export function getSourceDetail(sourceId: string) {
  return apiRequest<SourceDetail>(sourcePath(sourceId))
}

export function getSourceText(sourceId: string, versionId: string) {
  return apiRequest<SourceText>(`${sourcePath(sourceId)}/versions/${encodeURIComponent(versionId)}/text`)
}

export interface PdfReviewPage { page_number: number; review_status: 'pending' | 'confirmed' | 'skipped' }
export interface PdfReview {
  sourceId: string
  sourceVersionId: string
  jobId: string
  reviewVersion: number
  candidate: {
    pageCount: number
    pages: { pageNumber: number; reviewStatus: string }[]
    blocks: { blockId: string; kind: 'text' | 'image' | 'table'; text: string; providerType?: string;
      locator: { pageNumber: number }; image?: { artifactId: string };
      table?: { tableId: string; structureStatus: string; rowCount: number | null;
        columnCount: number | null; cells: { row: number; column: number; rowSpan: number;
          columnSpan: number; text: string; headerRole: string }[]; previewArtifactId?: string | null } }[]
    artifacts: { artifactId: string; pageNumber: number; mediaType: string; width: number; height: number }[]
  }
  pages: PdfReviewPage[]
}

export function getPdfReview(source: string, version: string, job: string) {
  return apiRequest<PdfReview>(`${sourcePath(source)}/versions/${encodeURIComponent(version)}/processing-jobs/${encodeURIComponent(job)}/pdf-review`)
}
export async function updatePdfReviewPage(source: string, version: string, job: string, page: number,
  expectedVersion: number, reviewStatus: 'confirmed' | 'skipped', blockEdits: Record<string, unknown>[]) {
  const token = await fetchCsrfToken()
  return apiRequest<PdfReview>(`${sourcePath(source)}/versions/${encodeURIComponent(version)}/processing-jobs/${encodeURIComponent(job)}/pdf-review/pages/${page}`, {
    method: 'PUT', headers: { 'Content-Type': 'application/json', 'X-CSRF-Token': token },
    body: JSON.stringify({ expectedVersion, reviewStatus, blockEdits }),
  })
}
export function publishPdfReview(source: string, version: string, job: string, expectedVersion: number) {
  return apiPost<{ parsingRevisionId: string }>(`${sourcePath(source)}/versions/${encodeURIComponent(version)}/processing-jobs/${encodeURIComponent(job)}/pdf-review/publish`, { expectedVersion })
}
export function pdfReviewArtifact(source: string, version: string, job: string, artifact: string) {
  return `/api/v1${sourcePath(source)}/versions/${encodeURIComponent(version)}/processing-jobs/${encodeURIComponent(job)}/pdf-review/artifacts/${encodeURIComponent(artifact)}`
}
export function retryPdfProcessing(source: string, version: string, job: string) {
  return apiPost<{ jobId: string; retryOfJobId: string }>(`${sourcePath(source)}/versions/${encodeURIComponent(version)}/processing-jobs/${encodeURIComponent(job)}/retry`, {})
}

export async function downloadSourceOriginal(sourceId: string, versionId: string) {
  let response: Response
  try {
    response = await fetch(`/api/v1${sourcePath(sourceId)}/versions/${encodeURIComponent(versionId)}/original`, {
      credentials: 'include',
      cache: 'no-store',
      headers: { Accept: '*/*' },
    })
  } catch {
    throw new ApiError('无法连接服务，请检查服务状态后重试。', 0, 'NETWORK_ERROR')
  }
  if (!response.ok) {
    let message = `服务暂时不可用（${response.status}）。`
    try {
      const envelope = await response.json() as { error?: { message?: string; code?: string; details?: Record<string, string> } }
      throw new ApiError(envelope.error?.message ?? message, response.status, envelope.error?.code, envelope.error?.details)
    } catch (error) {
      if (error instanceof ApiError) throw error
      throw new ApiError(message, response.status)
    }
  }
  const disposition = response.headers.get('Content-Disposition') ?? ''
  const encoded = disposition.match(/filename\*=UTF-8''([^;]+)/i)?.[1]
  const plain = disposition.match(/filename="?([^";]+)"?/i)?.[1]
  let fileName = 'source-download'
  try { if (encoded) fileName = decodeURIComponent(encoded) } catch { /* fallback to the plain header/name */ }
  if (fileName === 'source-download' && plain) fileName = plain
  return { blob: await response.blob(), fileName }
}

/** Fetch an authorized original for an in-page viewer; bytes are held in memory only. */
export async function readSourceOriginal(sourceId: string, versionId: string, expectedBytes: number, signal?: AbortSignal) {
  if (!Number.isSafeInteger(expectedBytes) || expectedBytes < 1) {
    throw new ApiError('原件大小信息无效。', 0, 'INVALID_SOURCE_SIZE')
  }
  let response: Response
  try {
    response = await fetch(`/api/v1${sourcePath(sourceId)}/versions/${encodeURIComponent(versionId)}/original`, {
      credentials: 'include', cache: 'no-store', headers: { Accept: 'application/pdf' }, signal,
    })
  } catch {
    throw new ApiError('无法连接服务，请检查服务状态后重试。', 0, 'NETWORK_ERROR')
  }
  if (!response.ok) {
    let message = `服务暂时不可用（${response.status}）。`
    try {
      const envelope = await response.json() as { error?: { message?: string; code?: string; details?: Record<string, string> } }
      throw new ApiError(envelope.error?.message ?? message, response.status, envelope.error?.code, envelope.error?.details)
    } catch (error) {
      if (error instanceof ApiError) throw error
      throw new ApiError(message, response.status)
    }
  }
  if (response.headers.get('Content-Type')?.split(';')[0]?.trim().toLowerCase() !== 'application/pdf') {
    throw new ApiError('服务返回的原文件不是 PDF。', response.status, 'INVALID_SOURCE_MEDIA_TYPE')
  }
  const reader = response.body?.getReader()
  if (!reader) throw new ApiError('原件读取失败。', 0, 'SOURCE_STORAGE_UNAVAILABLE')
  const bytes = new Uint8Array(expectedBytes)
  let offset = 0
  try {
    while (true) {
      const { done, value } = await reader.read()
      if (done) break
      if (offset + value.byteLength > expectedBytes) {
        throw new ApiError('原件大小与记录不符。', 0, 'SOURCE_SIZE_MISMATCH')
      }
      bytes.set(value, offset)
      offset += value.byteLength
    }
    if (offset !== expectedBytes) throw new ApiError('原件不完整。', 0, 'SOURCE_SIZE_MISMATCH')
    return bytes
  } finally {
    await reader.cancel()
    reader.releaseLock()
  }
}
export function retryProcessing(result: PublishedSource) {
  return apiPost<{ jobId: string }>(`${sourcePath(result.sourceId)}/versions/${encodeURIComponent(result.sourceVersionId)}/processing-jobs/${encodeURIComponent(result.processing.jobId)}/retry`, {})
}

export function completeSourceUpload(collectionId: string, uploadId: string) {
  return apiPost<PublishedSource>(`${collectionPath(collectionId)}/source-uploads/${encodeURIComponent(uploadId)}/complete`, {})
}

export function removeSourceFromCollection(collectionId: string, linkId: string) {
  return apiDelete(`${collectionPath(collectionId)}/source-links/${encodeURIComponent(linkId)}`)
}

export function previewSourceDeletion(sourceId: string) {
  return apiRequest<SourceDeletionImpact>(`${sourcePath(sourceId)}/deletion-preview`)
}

export function confirmSourceDeletion(sourceId: string, impactVersion: string) {
  return apiPost<SourceDeletionStatus>(`${sourcePath(sourceId)}/deletions`, { impactVersion })
}

export function getSourceDeletionStatus(sourceId: string, deletionId: string) {
  return apiRequest<SourceDeletionStatus>(`${sourcePath(sourceId)}/deletions/${encodeURIComponent(deletionId)}`)
}

export function retrySourceDeletion(sourceId: string, deletionId: string) {
  return apiPost<SourceDeletionStatus>(`${sourcePath(sourceId)}/deletions/${encodeURIComponent(deletionId)}/retry`, {})
}


export interface SourceIndexStatus {
  buildId: string | null
  state: string
  parsingRevisionId: string
  chunkCount: number
  failureCode: string | null
  retryable: boolean
}
export interface TextLocator { kind: 'textRange'; startCodePoint: number; endCodePoint: number }
export interface SourceCitation {
  sourceId: string
  sourceVersionId: string
  parsingRevisionId: string
  buildId: string
  chunkId: string
  parentId: string
  title: string
  snippet: string
  text: string
  exactMatchLocator: TextLocator
  contextLocator: TextLocator
  contextTruncated: boolean
  isCurrent: boolean
  physicalPages?: number[]
  distance?: number
}
export function searchCollection(collection: string, query: string) {
  return apiPost<{ results: SourceCitation[]; notIndexedCount: number; scopeDigest: string }>(
    `/collections/${encodeURIComponent(collection)}/search`, { query })
}
export function getSourceCitation(hit: SourceCitation) {
  return apiRequest<SourceCitation>(`/sources/${hit.sourceId}/versions/${hit.sourceVersionId}/parsing-revisions/${hit.parsingRevisionId}/chunks/${hit.chunkId}?buildId=${encodeURIComponent(hit.buildId)}`)
}
export function retrySourceIndex(source: string, version: string, build: string, key: string) {
  return apiPost<SourceIndexStatus>(`/sources/${source}/versions/${version}/index-builds/${build}/retry`, {}, { 'Idempotency-Key': key })
}
