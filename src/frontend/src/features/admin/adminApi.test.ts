import { describe, expect, it, vi } from 'vitest'
import { adminApi } from './adminApi'

describe('admin Route and Stop API', () => {
  it('sends session CSRF token with a Stop write', async () => {
    const fetcher = vi.fn()
      .mockResolvedValueOnce({ ok: true, json: async () => ({ headerName: 'X-CSRF-TOKEN', token: 'token' }) })
      .mockResolvedValueOnce({ ok: true, status: 201, json: async () => ({ id: 'id', name: 'A' }) })
    vi.stubGlobal('fetch', fetcher)
    await adminApi.saveStop(null, { name: 'A', address: 'Street', active: true })
    expect(fetcher.mock.calls[1][0]).toBe('/api/v1/admin/stops')
    expect(fetcher.mock.calls[1][1]).toMatchObject({ method: 'POST', credentials: 'same-origin',
      headers: { 'Content-Type': 'application/json', 'X-CSRF-TOKEN': 'token' } })
  })

  it('shows the permission error from an admin read', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false, status: 403,
      json: async () => ({ code: 'ACCESS_DENIED' }) }))
    await expect(adminApi.routes()).rejects.toThrow(/Quản trị viên/)
  })
})
