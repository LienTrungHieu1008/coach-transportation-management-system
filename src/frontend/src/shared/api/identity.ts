export type AccountRole = 'PASSENGER' | 'STAFF' | 'ADMINISTRATOR'

export type AccountSession = {
  accountId: string
  fullName: string
  role: AccountRole
}

type CsrfToken = { headerName: string; token: string }
let csrf: CsrfToken | undefined

export class LoginError extends Error {}

function request(path: string, options?: RequestInit) {
  return fetch(path, { credentials: 'same-origin', cache: 'no-store', ...options })
}

function isObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null
}

async function accountFrom(response: Response): Promise<AccountSession> {
  const value: unknown = await response.json()
  if (isObject(value) && typeof value.accountId === 'string' && typeof value.fullName === 'string'
    && (value.role === 'PASSENGER' || value.role === 'STAFF' || value.role === 'ADMINISTRATOR')) {
    return { accountId: value.accountId, fullName: value.fullName, role: value.role }
  }
  throw new Error('Invalid session response')
}

export async function getCsrfToken(): Promise<CsrfToken> {
  if (csrf) return csrf
  const response = await request('/api/session/csrf')
  if (!response.ok) throw new Error('Unable to load CSRF token')
  const value: unknown = await response.json()
  if (!isObject(value) || value.headerName !== 'X-CSRF-TOKEN' || typeof value.token !== 'string' || !value.token) {
    throw new Error('Invalid CSRF response')
  }
  csrf = { headerName: value.headerName, token: value.token }
  return csrf
}

export async function restoreSession(signal?: AbortSignal): Promise<AccountSession | null> {
  const response = await request('/api/v1/auth/session', { signal })
  if (response.status === 401) {
    csrf = undefined
    return null
  }
  if (!response.ok) throw new Error('Unable to load session')
  return accountFrom(response)
}

export async function login(email: string, password: string): Promise<AccountSession> {
  csrf = undefined
  const { headerName, token } = await getCsrfToken()
  const response = await request('/api/v1/auth/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', [headerName]: token },
    body: JSON.stringify({ email, password }),
  })
  if (response.status === 429) {
    const seconds = Number(response.headers.get('Retry-After'))
    const retry = Number.isFinite(seconds) && seconds > 0 ? ` sau ${seconds} giây` : ' sau ít phút'
    throw new LoginError(`Tạm thời không thể đăng nhập. Vui lòng thử lại${retry}.`)
  }
  if (response.status === 401) {
    throw new LoginError('Không thể đăng nhập. Vui lòng kiểm tra email và mật khẩu.')
  }
  if (response.status === 400) {
    throw new LoginError('Vui lòng kiểm tra định dạng email và mật khẩu.')
  }
  if (response.status === 409) {
    const account = await restoreSession()
    if (account) return account
    throw new LoginError('Phiên đã thay đổi. Vui lòng thử đăng nhập lại.')
  }
  if (!response.ok) throw new Error('Unable to log in')

  csrf = undefined
  const account = await accountFrom(response)
  // The login already succeeded. A later write can retry loading the token.
  await getCsrfToken().catch(() => undefined)
  return account
}
