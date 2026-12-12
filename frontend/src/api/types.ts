export interface Identity {
  userId: string
  username: string
  displayName: string
  role: 'user' | 'admin' | string
  status: string
  learnerId: string | null
}

export interface Collection { collectionId: string; name: string; visibility: string; createdAt: string }
export interface CollectionDetail { collectionId: string; name: string; state: string; version: number; sourceCount: number; createdAt: string; updatedAt: string }
export interface SourceSummary {
  sourceId: string; title: string; kind: string; mediaType: string; format: string; byteSize: number
  createdAt: string; originalAvailable: boolean | null; storageCheckedAt: string | null
  readable: boolean; searchable: boolean; planningEligible: boolean; isCurrentVersion: boolean
}
export interface SourceItem { kind: string; linkId: string; source: SourceSummary; linkedAt: string; selectedVersionId: string; linkVersion: number }
export interface SourcePage { items: SourceItem[]; nextCursor: string | null }
export interface SourceDetail {
  source: SourceSummary; sourceVersionId: string; activeParsingRevisionId: string | null
  processing: { jobId: string; state: string; attempt: number | null; failureCode: string | null; retryable: boolean | null; resultId: string | null; updatedAt: string | null } | null
  indexing: string | null; indexBuild: IndexBuild | null
}
export interface IndexBuild { buildId?: string; state: string; parsingRevisionId?: string; chunkCount?: number; failureCode?: string | null; retryable?: boolean; updatedAt?: string; attempt?: number }
export interface SearchResult {
  sourceId: string; sourceVersionId: string; parsingRevisionId: string; buildId: string; chunkId: string; parentId?: string
  title: string; snippet: string; text?: string; exactMatchLocator?: unknown; contextLocator?: unknown; contextTruncated?: boolean; isCurrent?: boolean; distance?: number
}
export interface SearchResponse { results: SearchResult[]; notIndexedCount: number; scopeDigest: string }
export interface Published { sourceId: string; sourceVersionId: string; reused: boolean; processing: { jobId: string; statusUrl: string } }
export interface UploadStatus { state: string; expiresAt: string; confirmBy: string; result: Published | null; slotReleased: boolean; cleanupState: string; updatedAt: string }
export interface PdfReview { sourceId: string; sourceVersionId: string; jobId: string; reviewVersion: number; candidate: Record<string, unknown>; pages: Array<Record<string, unknown>> }
export interface AdminUser { userId: string; username: string; displayName: string; role: string; status: string; learnerId: string | null; version: number }
export interface PlatformSnapshot {
  version: number; pdfEnabled: boolean; pdfMaxFileBytes: number; textMaxFileBytes: number; mineruModelVersion: string
  topK: number; mineruKeyConfigured: boolean; pdfLimits: Record<string, number>
}
