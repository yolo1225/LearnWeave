export interface ApiEnvelope<T> {
  requestId?: string
  data: T | null
  error: { code?: string; message?: string; details?: Record<string, string> } | null
}

export class ApiError extends Error {
  constructor(message: string, readonly status: number, readonly code?: string, readonly details?: Record<string, string>) {
    super(message)
    this.name = 'ApiError'
  }
}

export async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  let response: Response
  try {
    response = await fetch(`/api/v1${path}`, {
      ...init,
      credentials: 'include',
      cache: 'no-store',
      headers: { Accept: 'application/json', ...init.headers },
    })
  } catch {
    throw new ApiError('无法连接服务，请检查 Java 服务后重试。', 0, 'NETWORK_ERROR')
  }

  if (response.status === 204) return undefined as T
  let envelope: ApiEnvelope<T> | null = null
  try { envelope = await response.json() as ApiEnvelope<T> } catch { /* non-JSON server response */ }
  if (!response.ok || !envelope || envelope.error) {
    const code = envelope?.error?.code
    const message = safeMessage(response.status, code, envelope?.error?.message)
    throw new ApiError(message, response.status, code, envelope?.error?.details ?? undefined)
  }
  if (envelope.data === null || envelope.data === undefined) throw new ApiError('服务返回了无法识别的响应。', response.status, 'INVALID_RESPONSE')
  return envelope.data
}

function safeMessage(status: number, code?: string, serverMessage?: string): string {
  if (status === 401) return '登录状态已失效，请重新登录。'
  if (status === 403) return '当前账号无权执行此操作。'
  if (status === 404) return '内容不存在或当前账号无权查看。'
  if (status === 409) {
    if (code === 'PDF_REVIEW_VERSION_CONFLICT' || code === 'VERSION_CONFLICT') return '内容已被其他操作更新，请刷新后重试。'
    if (code === 'PDF_REVIEW_INCOMPLETE') return '请先确认或跳过每一页，再发布解析修订。'
    if (code === 'PDF_ARTIFACTS_PENDING') return '页面预览仍在保存，请稍后刷新。'
    if (code === 'PLATFORM_CONFIG_VERSION_CONFLICT' || code === 'RUNTIME_CONFIG_VERSION_CONFLICT') return '配置已被其他管理员修改，请刷新后重新检查。'
  }
  if (status === 422 && code === 'VALIDATION_ERROR') return serverMessage || '输入内容未通过校验。'
  if (status === 429) return '请求过于频繁，请稍后重试。'
  if (status >= 500) return '服务暂时不可用，请稍后重试。'
  return serverMessage || '请求未能完成。'
}

async function csrfToken(): Promise<string> {
  // Reuse the session-bound cookie, including when access has expired and refresh is needed.
  const cookie = document.cookie.split(';').map(value => value.trim()).find(value => value.startsWith('csrf_token='))
  const existing = cookie?.slice('csrf_token='.length)
  if (existing) return decodeURIComponent(existing)
  const result = await request<{ csrfToken: string }>('/auth/csrf')
  if (!result.csrfToken) throw new ApiError('安全校验初始化失败，请刷新后重试。', 0, 'CSRF_UNAVAILABLE')
  return result.csrfToken
}

export async function write<T>(path: string, method: 'POST' | 'PUT' | 'PATCH' | 'DELETE', body?: unknown, headers: Record<string, string> = {}): Promise<T> {
  const token = await csrfToken()
  const hasBody = body !== undefined
  return request<T>(path, {
    method,
    headers: { ...(hasBody ? { 'Content-Type': 'application/json' } : {}), ...headers, 'X-CSRF-Token': token },
    body: hasBody ? JSON.stringify(body) : undefined,
  })
}

export function uploadSigned(url: string, method: string, headers: Record<string, string>, file: File, signal?: AbortSignal): Promise<Response> {
  return fetch(url, { method, headers, body: file, signal })
}
