import { apiRequest } from '../../shared/api/httpClient'

export type Stop = { id: string; name: string; address: string; active: boolean; everUsed: boolean }
export type Route = { id: string; code: string; name: string; active: boolean; everAssigned: boolean; stops: { id: string; name: string; order: number }[] }
export type StopInput = { name: string; address: string; active: boolean }
export type RouteInput = { code: string; name: string; stopIds: string[]; active: boolean }

export const adminApi = {
  stops: () => apiRequest<Stop[]>('/api/v1/admin/stops'),
  routes: () => apiRequest<Route[]>('/api/v1/admin/routes'),
  saveStop: (id: string | null, input: StopInput) => apiRequest<Stop>(id ? `/api/v1/admin/stops/${id}` : '/api/v1/admin/stops', { method: id ? 'PUT' : 'POST', body: input }),
  saveRoute: (id: string | null, input: RouteInput) => apiRequest<Route>(id ? `/api/v1/admin/routes/${id}` : '/api/v1/admin/routes', { method: id ? 'PUT' : 'POST', body: input }),
  deleteStop: (id: string) => apiRequest<void>(`/api/v1/admin/stops/${id}`, { method: 'DELETE', expectEmpty: true }),
  deleteRoute: (id: string) => apiRequest<void>(`/api/v1/admin/routes/${id}`, { method: 'DELETE', expectEmpty: true }),
}
