export interface ApiEnvelope<T> {
  requestId?: string
  data: T | null
  error: { code?: string; message?: string; details?: Record<string, string> } | null
}

export class ApiError extends Error {
  constructor(
    message: string,
    readonly status: number,
    readonly code?: string,
    readonly details?: Record<string, string>,
  ) {
    super(message)
    this.name = 'ApiError'
  }
}

export async function apiRequest<T>(path: string, init: RequestInit = {}): Promise<T> {
  let response: Response
  try {
    response = await fetch(`/api/v1${path}`, {
      ...init,
      credentials: 'include',
      cache: 'no-store',
      headers: { Accept: 'application/json', ...init.headers },
    })
  } catch {
    throw new ApiError('无法连接服务，请检查服务状态后重试。', 0, 'NETWORK_ERROR')
  }

  let envelope: ApiEnvelope<T> | null = null
  try {
    envelope = (await response.json()) as ApiEnvelope<T>
  } catch {
    // Keep a useful fallback for proxy errors or non-JSON gateway responses.
  }

  if (!response.ok || !envelope || envelope.error) {
    throw new ApiError(
      envelope?.error?.message ?? `服务暂时不可用（${response.status}）。`,
      response.status,
      envelope?.error?.code,
      envelope?.error?.details ?? undefined,
    )
  }
  if (envelope.data === null || envelope.data === undefined) {
    throw new ApiError('服务返回了无法识别的响应。', response.status, 'INVALID_RESPONSE')
  }
  return envelope.data
}

export async function fetchCsrfToken(): Promise<string> {
  const result = await apiRequest<{ csrfToken: string }>('/auth/csrf')
  if (!result.csrfToken) throw new ApiError('安全校验初始化失败，请刷新页面重试。', 0, 'CSRF_UNAVAILABLE')
  return result.csrfToken
}

export async function apiPost<T>(path: string, body?: unknown, extraHeaders: Record<string, string> = {}): Promise<T> {
  const token = await fetchCsrfToken()
  return apiRequest<T>(path, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', ...extraHeaders, 'X-CSRF-Token': token },
    body: body === undefined ? undefined : JSON.stringify(body),
  })
}

export async function apiPatch<T>(path: string, body: unknown, extraHeaders: Record<string, string> = {}): Promise<T> {
  const token = await fetchCsrfToken()
  return apiRequest<T>(path, {
    method: 'PATCH',
    headers: { 'Content-Type': 'application/json', ...extraHeaders, 'X-CSRF-Token': token },
    body: JSON.stringify(body),
  })
}

export async function apiDelete(path: string): Promise<void> {
  const token = await fetchCsrfToken()
  let response: Response
  try {
    response = await fetch(`/api/v1${path}`, {
      method: 'DELETE',
      credentials: 'include',
      cache: 'no-store',
      headers: { Accept: 'application/json', 'X-CSRF-Token': token },
    })
  } catch {
    throw new ApiError('无法连接服务，请检查服务状态后重试。', 0, 'NETWORK_ERROR')
  }

  if (response.status === 204) return

  let envelope: ApiEnvelope<unknown> | null = null
  try {
    envelope = (await response.json()) as ApiEnvelope<unknown>
  } catch {
    // Keep a useful fallback for proxy errors or non-JSON gateway responses.
  }
  if (!response.ok || !envelope || envelope.error) {
    throw new ApiError(
      envelope?.error?.message ?? `服务暂时不可用（${response.status}）。`,
      response.status,
      envelope?.error?.code,
      envelope?.error?.details ?? undefined,
    )
  }
}

export function readCsrfCookie(): string | null {
  const match = document.cookie.match(/(?:^|;\s*)csrf_token=([^;]+)/)
  return match ? decodeURIComponent(match[1] ?? '') : null
}
