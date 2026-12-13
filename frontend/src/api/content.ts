import { request, write } from './client'
import type { Collection, CollectionDetail, IndexBuild, PdfReview, SearchResponse, SourceDetail, SourcePage, UploadStatus } from './types'

export const listCollections = () => request<Collection[]>('/collections')
export const createCollection = (name: string) => write<Collection>('/collections', 'POST', { name })
export const getCollection = (id: string) => request<CollectionDetail>(`/collections/${id}`)
export const renameCollection = (id: string, name: string, expectedVersion: number) => write<CollectionDetail>(`/collections/${id}`, 'PATCH', { name, expectedVersion })
export const deleteCollection = (id: string, version: number) => write<void>(`/collections/${id}?expectedVersion=${encodeURIComponent(String(version))}`, 'DELETE')

export const listSources = (collectionId: string, cursor?: string) => {
  const query = new URLSearchParams({ limit: '20' })
  if (cursor) query.set('cursor', cursor)
  return request<SourcePage>(`/collections/${collectionId}/sources?${query}`)
}
export const removeSourceLink = (collectionId: string, linkId: string) => write<void>(`/collections/${collectionId}/source-links/${linkId}`, 'DELETE')
export const getSource = (id: string) => request<SourceDetail>(`/sources/${id}`)
export const getSourceText = (id: string, versionId: string) => request<{ sourceId: string; sourceVersionId: string; parsingRevisionId: string; text: string; blocks: Array<Record<string, unknown>> }>(`/sources/${id}/versions/${versionId}/text`)
export const getJob = (id: string, versionId: string, jobId: string) => request<{ jobId: string; state: string; attempt: number; failureCode: string | null; retryable: boolean; resultId: string | null; updatedAt: string }>(`/sources/${id}/versions/${versionId}/processing-jobs/${jobId}`)
export const retryJob = (id: string, versionId: string, jobId: string) => write<{ jobId: string; retryOfJobId: string }>(`/sources/${id}/versions/${versionId}/processing-jobs/${jobId}/retry`, 'POST', {})

export const capabilities = () => request<{ configVersion: number; formats: string[]; pdfMaxFileBytes: number; textMaxFileBytes: number }>('/source-capabilities')
export const prepareUpload = (collectionId: string, file: File, key: string) => write<{ uploadId: string; expiresAt: string; confirmBy: string; upload: { method: string; url: string; headers: Record<string, string> } }>(`/collections/${collectionId}/source-uploads`, 'POST', { fileName: file.name, byteSize: file.size, externalProcessingConsent: file.name.toLowerCase().endsWith('.pdf') }, { 'Idempotency-Key': key })
export const completeUpload = (collectionId: string, uploadId: string) => write<{ sourceId: string; sourceVersionId: string; reused: boolean; processing: { jobId: string; statusUrl: string } }>(`/collections/${collectionId}/source-uploads/${uploadId}/complete`, 'POST', {})
export const uploadStatus = (collectionId: string, uploadId: string) => request<UploadStatus>(`/collections/${collectionId}/source-uploads/${uploadId}`)
export const cancelUpload = (collectionId: string, uploadId: string) => write<UploadStatus>(`/collections/${collectionId}/source-uploads/${uploadId}/cancel`, 'POST', {})

export const deletionPreview = (sourceId: string) => request<{ sourceId: string; impactVersion: string; collectionIds: string[]; processingJobs: number; parsingRevisions: number; sharedOriginal: boolean; unavailableScopes: string[] }>(`/sources/${sourceId}/deletion-preview`)
export const deleteSource = (sourceId: string, impactVersion: string) => write<{ deletionId: string; sourceId: string; state: string; stage: string; attempt: number; failureCode: string | null; requestedAt: string; updatedAt: string }>(`/sources/${sourceId}/deletions`, 'POST', { impactVersion })
export const deletionStatus = (sourceId: string, deletionId: string) => request<{ deletionId: string; sourceId: string; state: string; stage: string; attempt: number; failureCode: string | null; requestedAt: string; updatedAt: string }>(`/sources/${sourceId}/deletions/${deletionId}`)
export const retryDeletion = (sourceId: string, deletionId: string) => write<{ deletionId: string; sourceId: string; state: string; stage: string; attempt: number; failureCode: string | null; requestedAt: string; updatedAt: string }>(`/sources/${sourceId}/deletions/${deletionId}/retry`, 'POST', {})

export const searchCollection = (collectionId: string, query: string) => write<SearchResponse>(`/collections/${collectionId}/search`, 'POST', { query })
export const indexStatus = (sourceId: string, versionId: string) => request<IndexBuild>(`/sources/${sourceId}/versions/${versionId}/index-builds`)
export const retryIndex = (sourceId: string, versionId: string, buildId: string) => write<IndexBuild>(`/sources/${sourceId}/versions/${versionId}/index-builds/${buildId}/retry`, 'POST', {}, { 'Idempotency-Key': crypto.randomUUID() })
export const citation = (result: { sourceId: string; sourceVersionId: string; parsingRevisionId: string; chunkId: string; buildId: string }) => request<Record<string, unknown>>(`/sources/${result.sourceId}/versions/${result.sourceVersionId}/parsing-revisions/${result.parsingRevisionId}/chunks/${result.chunkId}?buildId=${encodeURIComponent(result.buildId)}`)

export const getPdfReview = (source: string, version: string, job: string) => request<PdfReview>(`/sources/${source}/versions/${version}/processing-jobs/${job}/pdf-review`)
export const savePdfPage = (source: string, version: string, job: string, page: number, body: { expectedVersion: number; reviewStatus: 'confirmed' | 'skipped'; blockEdits: Array<Record<string, unknown>> }) => write<PdfReview>(`/sources/${source}/versions/${version}/processing-jobs/${job}/pdf-review/pages/${page}`, 'PUT', body)
export const publishPdfReview = (source: string, version: string, job: string, expectedVersion: number) => write<{ parsingRevisionId: string }>(`/sources/${source}/versions/${version}/processing-jobs/${job}/pdf-review/publish`, 'POST', { expectedVersion })
export const pdfArtifactUrl = (source: string, version: string, job: string, artifact: string) => `/api/v1/sources/${source}/versions/${version}/processing-jobs/${job}/pdf-review/artifacts/${artifact}`

export const readOriginal = (source: string, version: string, signal?: AbortSignal) => fetch(`/api/v1/sources/${source}/versions/${version}/original`, { credentials: 'include', cache: 'no-store', signal }).then(async (response) => {
  if (!response.ok) throw new Error(response.status === 401 ? '登录状态已失效，请重新登录。' : response.status === 404 ? '原件不可用或无权读取。' : '原件读取失败。')
  return response.blob()
})
