import { afterEach, expect, it, vi } from 'vitest'
import { adminApi } from './adminApi'

afterEach(() => vi.unstubAllGlobals())

it('shows the server permission error through the shared API client', async () => {
  const fetcher = vi.fn().mockResolvedValue({
    ok: false,
    status: 403,
    headers: new Headers(),
    text: async () => JSON.stringify({
      code: 'ACCESS_DENIED', message: 'Request is not permitted.', fieldErrors: [],
    }),
  })
  vi.stubGlobal('fetch', fetcher)
  await expect(adminApi.routes()).rejects.toThrow('Request is not permitted.')
  expect(fetcher).toHaveBeenCalledOnce()
  expect(fetcher.mock.calls[0][0]).toBe('/api/v1/admin/routes')
  expect(fetcher.mock.calls[0][1]).toMatchObject({ credentials: 'same-origin', cache: 'no-store' })
})
