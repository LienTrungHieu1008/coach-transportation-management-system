import { beforeEach, describe, expect, it, vi } from 'vitest'
import { apiRequest } from '../../shared/api/httpClient'
import { adminApi } from './adminApi'

vi.mock('../../shared/api/httpClient', () => ({ apiRequest: vi.fn() }))

const request = vi.mocked(apiRequest)

describe('admin Route and Stop API', () => {
  beforeEach(() => request.mockReset())

  it('uses the shared session and CSRF client for Stop and Route writes', async () => {
    request.mockResolvedValue({ id: 'created' })
    const stop = { name: 'A', address: 'Street', active: true }
    const route = { code: 'A-B', name: 'A to B', stopIds: ['a', 'b'], active: true }
    await adminApi.saveStop(null, stop)
    await adminApi.saveRoute('route-id', route)
    await adminApi.deleteStop('stop-id')
    expect(request).toHaveBeenNthCalledWith(1, '/api/v1/admin/stops', { method: 'POST', body: stop })
    expect(request).toHaveBeenNthCalledWith(2, '/api/v1/admin/routes/route-id', { method: 'PUT', body: route })
    expect(request).toHaveBeenNthCalledWith(3, '/api/v1/admin/stops/stop-id', { method: 'DELETE', expectEmpty: true })
  })

  it('uses the shared client for Administrator reads', async () => {
    request.mockResolvedValue([])
    await adminApi.routes()
    await adminApi.stops()
    expect(request).toHaveBeenNthCalledWith(1, '/api/v1/admin/routes')
    expect(request).toHaveBeenNthCalledWith(2, '/api/v1/admin/stops')
  })
})
