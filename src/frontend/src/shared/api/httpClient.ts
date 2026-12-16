export type ApiFieldError = {
  field: string
  message: string
}

export type ApiErrorBody = {
  code: string
  message: string
  fieldErrors: ApiFieldError[]
}

export type ApiErrorKind =
  | 'unauthenticated'
  | 'forbidden'
  | 'csrf'
  | 'conflict'
  | 'validation'
  | 'not_found'
  | 'unavailable'
  | 'network'
  | 'invalid_response'
  | 'unknown'

export type CsrfTokenData = {
  headerName: string
  token: string
}

export class ApiClientError extends Error {
  readonly status: number
  readonly body: ApiErrorBody | null
  readonly kind: ApiErrorKind
  readonly retryAfterSeconds: number | null

  constructor(message: string, status: number, body: ApiErrorBody | null,
    kind?: ApiErrorKind, retryAfterSeconds: number | null = null) {
    super(message)
    this.name = 'ApiClientError'
    this.status = status
    this.body = body
    this.kind = kind ?? classifyHttpError(status, body)
    this.retryAfterSeconds = retryAfterSeconds
  }
}

function isObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

export function isAbortError(error: unknown): boolean {
  return isObject(error) && error.name === 'AbortError'
}

export function isApiErrorBody(value: unknown): value is ApiErrorBody {
  return (
    isObject(value) &&
    typeof value.code === 'string' &&
    typeof value.message === 'string' &&
    Array.isArray(value.fieldErrors) &&
    value.fieldErrors.every(
      item => isObject(item) && typeof item.field === 'string' && typeof item.message === 'string',
    )
  )
}

function isCsrfTokenData(value: unknown): value is CsrfTokenData {
  return (
    isObject(value) &&
    typeof value.headerName === 'string' &&
    value.headerName.trim().length > 0 &&
    typeof value.token === 'string' &&
    value.token.trim().length > 0
  )
}

function isCsrfErrorCode(code: string | undefined): boolean {
  if (!code) return false
  const upper = code.toUpperCase()
  return upper.includes('CSRF')
}

export function classifyHttpError(status: number, body: ApiErrorBody | null): ApiErrorKind {
  if (status === 401) return 'unauthenticated'
  if (status === 403) return isCsrfErrorCode(body?.code) ? 'csrf' : 'forbidden'
  if (status === 404) return 'not_found'
  if (status === 409) return 'conflict'
  if (status === 400 || status === 422) return 'validation'
  if (status === 503 || status === 502 || status === 504) return 'unavailable'
  if (status === 0) return 'network'
  return 'unknown'
}

type UnauthorizedListener = (error: ApiClientError) => void

const unauthorizedListeners = new Set<UnauthorizedListener>()
let sessionEpoch = 0

export function advanceSessionEpoch(): number {
  sessionEpoch += 1
  return sessionEpoch
}

export function getSessionEpoch(): number {
  return sessionEpoch
}

export function subscribeUnauthorized(listener: UnauthorizedListener): () => void {
  unauthorizedListeners.add(listener)
  return () => {
    unauthorizedListeners.delete(listener)
  }
}

function notifyUnauthorized(error: ApiClientError): void {
  for (const listener of unauthorizedListeners) {
    listener(error)
  }
}

let cachedCsrf: CsrfTokenData | null = null
let inFlightCsrf: Promise<CsrfTokenData> | null = null
let inFlightCsrfIsRefresh = false
let inFlightCsrfController: AbortController | null = null
let csrfGeneration = 0

function createAbortError(): Error {
  const err = new Error('The operation was aborted.')
  err.name = 'AbortError'
  return err
}

function awaitWithSignal<T>(promise: Promise<T>, signal?: AbortSignal): Promise<T> {
  if (!signal) return promise
  if (signal.aborted) return Promise.reject(createAbortError())
  return new Promise<T>((resolve, reject) => {
    const onAbort = () => {
      reject(createAbortError())
    }
    signal.addEventListener('abort', onAbort, { once: true })
    promise.then(
      value => {
        signal.removeEventListener('abort', onAbort)
        resolve(value)
      },
      error => {
        signal.removeEventListener('abort', onAbort)
        reject(error)
      },
    )
  })
}

async function fetchCsrfToken(generation: number, signal: AbortSignal): Promise<CsrfTokenData> {
  const response = await fetch('/api/session/csrf', {
    method: 'GET',
    credentials: 'same-origin',
    headers: { Accept: 'application/json' },
    cache: 'no-store',
    signal,
  })

  let payload: unknown = null
  try {
    payload = await response.json()
  } catch (error) {
    if (isAbortError(error)) throw error
  }

  if (!response.ok) {
    const errorBody = isApiErrorBody(payload) ? payload : null
    throw new ApiClientError(
      errorBody?.message ?? 'Không thể khởi tạo mã bảo vệ phiên (CSRF).',
      response.status,
      errorBody,
      response.status === 403 ? 'csrf' : undefined,
    )
  }

  if (!isCsrfTokenData(payload)) {
    throw new ApiClientError(
      'Phản hồi CSRF không hợp lệ.',
      response.status,
      null,
      'invalid_response',
    )
  }

  // Only populate cache if clearToken()/refreshToken() has not invalidated this generation.
  if (generation === csrfGeneration) {
    cachedCsrf = payload
  }
  return payload
}

function startCsrfFetch(isRefresh: boolean): Promise<CsrfTokenData> {
  const generation = csrfGeneration
  const controller = new AbortController()
  inFlightCsrfController = controller
  inFlightCsrfIsRefresh = isRefresh
  const request = fetchCsrfToken(generation, controller.signal).finally(() => {
    if (inFlightCsrf === request) {
      inFlightCsrf = null
      inFlightCsrfIsRefresh = false
      inFlightCsrfController = null
    }
  })
  inFlightCsrf = request
  return request
}

export const csrfManager = {
  getCachedToken(): CsrfTokenData | null {
    return cachedCsrf
  },

  clearToken(): void {
    csrfGeneration += 1
    cachedCsrf = null
    inFlightCsrf = null
    inFlightCsrfIsRefresh = false
    inFlightCsrfController?.abort()
    inFlightCsrfController = null
  },

  async ensureToken(signal?: AbortSignal): Promise<CsrfTokenData> {
    if (signal?.aborted) throw createAbortError()
    if (cachedCsrf) return cachedCsrf
    const shared = inFlightCsrf ?? startCsrfFetch(false)
    return awaitWithSignal(shared, signal)
  },

  /**
   * Refresh the CSRF token.
   * When `staleToken` is provided (e.g. after a 403 CSRF mismatch), concurrent refresh callers
   * coalesce onto the same in-flight refresh or reuse an already-rotated token instead of
   * aborting each other. Omit `staleToken` after login/logout to force a fresh session token.
   */
  async refreshToken(signal?: AbortSignal, staleToken?: string): Promise<CsrfTokenData> {
    if (signal?.aborted) throw createAbortError()
    if (staleToken !== undefined) {
      if (cachedCsrf && cachedCsrf.token !== staleToken) {
        return cachedCsrf
      }
      if (inFlightCsrf && inFlightCsrfIsRefresh) {
        return awaitWithSignal(inFlightCsrf, signal)
      }
    }
    this.clearToken()
    const shared = startCsrfFetch(true)
    return awaitWithSignal(shared, signal)
  },
}

const MUTATING_METHODS = new Set(['POST', 'PUT', 'PATCH', 'DELETE'])

export type RequestOptions<T> = {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'
  body?: unknown
  signal?: AbortSignal
  headers?: Record<string, string>
  guard?: (value: unknown) => value is T
  /** Set true for endpoints where 401 is an expected probe result (e.g. GET /api/v1/auth/session). */
  suppressUnauthorizedEvent?: boolean
  /** Expect empty body such as 204 No Content. */
  expectEmpty?: boolean
}

function resolveUrl(path: string): string {
  if (path.startsWith('/api/')) return path
  return `/api/v1${path.startsWith('/') ? path : `/${path}`}`
}

async function parseResponseBody(response: Response): Promise<unknown> {
  if (response.status === 204) return undefined
  if (typeof response.text === 'function') {
    const text = await response.text()
    if (!text.trim()) return undefined
    try {
      return JSON.parse(text) as unknown
    } catch {
      return null
    }
  }
  try {
    return (await response.json()) as unknown
  } catch (error) {
    if (isAbortError(error)) throw error
    return null
  }
}

export async function apiRequest<T>(path: string, options: RequestOptions<T> = {}): Promise<T> {
  const method = options.method ?? 'GET'
  const isMutating = MUTATING_METHODS.has(method)
  const url = resolveUrl(path)
  const requestSessionEpoch = sessionEpoch

  const execute = async (csrf: CsrfTokenData | null): Promise<Response> => {
    const headers: Record<string, string> = {
      Accept: 'application/json',
      ...options.headers,
    }
    if (options.body !== undefined) {
      headers['Content-Type'] = 'application/json'
    }
    if (isMutating && csrf) {
      headers[csrf.headerName] = csrf.token
    }

    try {
      return await fetch(url, {
        method,
        credentials: 'same-origin',
        cache: 'no-store',
        headers,
        body: options.body !== undefined ? JSON.stringify(options.body) : undefined,
        signal: options.signal,
      })
    } catch (error) {
      if (isAbortError(error)) throw error
      throw new ApiClientError('Không thể kết nối máy chủ. Hãy kiểm tra mạng và thử lại.', 0, null, 'network')
    }
  }

  let csrf = isMutating ? await csrfManager.ensureToken(options.signal) : null
  let response = await execute(csrf)
  let parsed = await parseResponseBody(response)

  // Only refresh & retry once when 403 explicitly reports a CSRF error code.
  // Role/permission denials (e.g. ACCESS_DENIED) must fail fast without retrying.
  if (isMutating && response.status === 403) {
    const initialErrorBody = isApiErrorBody(parsed) ? parsed : null
    if (isCsrfErrorCode(initialErrorBody?.code)) {
      const previousToken = csrf?.token
      try {
        const refreshed = await csrfManager.refreshToken(options.signal, previousToken)
        if (refreshed.token !== previousToken) {
          csrf = refreshed
          response = await execute(csrf)
          parsed = await parseResponseBody(response)
        }
      } catch (refreshError) {
        if (isAbortError(refreshError)) throw refreshError
        // Keep the original 403 handling below if refresh fails.
      }
    }
  }

  if (!response.ok) {
    const errorBody = isApiErrorBody(parsed) ? parsed : null
    const defaultMessage =
      response.status === 401
        ? 'Phiên đăng nhập thiếu hoặc đã hết hạn.'
        : response.status === 403
          ? 'Bạn không có quyền thực hiện thao tác này hoặc mã bảo vệ phiên không hợp lệ.'
          : 'Yêu cầu không thể hoàn tất. Hãy thử lại.'
    const seconds = response.status === 429 ? Number(response.headers.get('Retry-After')) : NaN
    const retryAfterSeconds = Number.isSafeInteger(seconds) && seconds > 0 ? seconds : null
    const err = new ApiClientError(errorBody?.message ?? defaultMessage, response.status, errorBody,
      undefined, retryAfterSeconds)
    if (
      response.status === 401 &&
      !options.suppressUnauthorizedEvent &&
      requestSessionEpoch === sessionEpoch
    ) {
      notifyUnauthorized(err)
    }
    throw err
  }

  if (options.expectEmpty || response.status === 204) {
    return undefined as T
  }

  if (options.guard && !options.guard(parsed)) {
    throw new ApiClientError('Dịch vụ trả về dữ liệu không hợp lệ.', response.status, null, 'invalid_response')
  }

  return parsed as T
}
