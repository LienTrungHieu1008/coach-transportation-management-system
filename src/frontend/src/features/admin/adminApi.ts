export type Stop = { id: string; name: string; address: string; active: boolean; everUsed: boolean }
export type Route = { id: string; code: string; name: string; active: boolean; everAssigned: boolean; stops: { id: string; name: string; order: number }[] }
export type StopInput = { name: string; address: string; active: boolean }
export type RouteInput = { code: string; name: string; stopIds: string[]; active: boolean }

type ApiError = { code?: string; message?: string }

async function request<T>(path: string, method = 'GET', body?: StopInput | RouteInput): Promise<T> {
  const headers: Record<string, string> = {}
  if (body) headers['Content-Type'] = 'application/json'
  if (method !== 'GET') {
    const token = await fetch('/api/session/csrf', { credentials: 'same-origin', cache: 'no-store' })
    if (!token.ok) throw new Error('Không lấy được CSRF token.')
    const value = await token.json() as { token: string; headerName: string }
    headers[value.headerName] = value.token
  }
  const response = await fetch(path, { method, body: body ? JSON.stringify(body) : undefined,
    headers, credentials: 'same-origin', cache: 'no-store' })
  if (!response.ok) {
    const error = await response.json().catch(() => ({})) as ApiError
    if (response.status === 401) throw new Error('Cần đăng nhập bằng tài khoản Quản trị viên.')
    if (response.status === 403) throw new Error('Phiên không có quyền Quản trị viên hoặc CSRF token không hợp lệ.')
    throw new Error(error.message || `${error.code || 'REQUEST_FAILED'} (${response.status})`)
  }
  return response.status === 204 ? undefined as T : response.json() as Promise<T>
}

export const adminApi = {
  stops: () => request<Stop[]>('/api/v1/admin/stops'),
  routes: () => request<Route[]>('/api/v1/admin/routes'),
  saveStop: (id: string | null, input: StopInput) => request<Stop>(id ? `/api/v1/admin/stops/${id}` : '/api/v1/admin/stops', id ? 'PUT' : 'POST', input),
  saveRoute: (id: string | null, input: RouteInput) => request<Route>(id ? `/api/v1/admin/routes/${id}` : '/api/v1/admin/routes', id ? 'PUT' : 'POST', input),
  deleteStop: (id: string) => request<void>(`/api/v1/admin/stops/${id}`, 'DELETE'),
  deleteRoute: (id: string) => request<void>(`/api/v1/admin/routes/${id}`, 'DELETE'),
}
