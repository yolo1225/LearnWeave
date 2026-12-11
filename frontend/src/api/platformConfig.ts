import { apiRequest, fetchCsrfToken } from './client'

export interface PdfProcessingLimits {
  maxInputBytes: number
  maxPages: number
  maxArchiveBytes: number
  maxUncompressedBytes: number
  maxArchiveEntries: number
  maxJsonBytes: number
  maxBlocks: number
  maxTextCodePoints: number
  maxImages: number
  maxImageBytes: number
  maxImagePixels: number
  maxDerivedBytes: number
  maxTableRows: number
  maxTableColumns: number
  maxTableCells: number
  supplierTimeoutSeconds: number
}

export interface PlatformConfig {
  version: number
  pdfEnabled: boolean
  pdfMaxFileBytes: number
  textMaxFileBytes: number
  mineruModelVersion: string
  topK: number
  mineruKeyConfigured: boolean
  pdfLimits: PdfProcessingLimits
}

export interface PlatformConfigChanges {
  expectedVersion: number
  pdfEnabled: boolean
  pdfMaxFileBytes: number
  textMaxFileBytes: number
  mineruModelVersion: string
  topK: number
  mineruApiKey: string | null
  reason: string
  pdfLimits: PdfProcessingLimits
}

export function getPlatformConfig() {
  return apiRequest<PlatformConfig>('/admin/platform-config')
}

export interface EmbeddingConfig {
  version: string
  provider: string
  baseUrl: string
  model: string
  dimensions: number
  batchSize: number
  maxInputTokens: number
  externalProcessingAllowed: boolean
  apiKeyConfigured: boolean
  activeModel: string
  activeDimensions: number
  activeProfile: string
  blockedReason: string | null
  restartRequired: boolean
}

export function getEmbeddingConfig() {
  return apiRequest<EmbeddingConfig>('/admin/embedding-config')
}

export async function saveEmbeddingConfig(value: EmbeddingConfig, apiKey: string) {
  const csrf = await fetchCsrfToken()
  return apiRequest<EmbeddingConfig>('/admin/embedding-config', {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json', 'X-CSRF-Token': csrf },
    body: JSON.stringify({ expectedVersion: value.version, model: value.model,
      dimensions: value.dimensions, batchSize: value.batchSize, maxInputTokens: value.maxInputTokens,
      externalProcessingAllowed: value.externalProcessingAllowed, apiKey: apiKey.trim() || null }),
  })
}

export function getPlatformConfigHistory() {
  return apiRequest<PlatformConfig[]>('/admin/platform-config/revisions')
}

export async function savePlatformConfig(changes: PlatformConfigChanges) {
  const csrf = await fetchCsrfToken()
  return apiRequest<PlatformConfig>('/admin/platform-config', {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json', 'X-CSRF-Token': csrf },
    body: JSON.stringify(changes),
  })
}
