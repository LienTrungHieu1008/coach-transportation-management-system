import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiClientError, apiRequest, csrfManager, subscribeUnauthorized } from './httpClient'

function jsonResponse(body: unknown, status = 200) {
  return new Response(body === undefined ? null : JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

describe('shared httpClient & CSRF manager', () => {
  const fetchMock = vi.fn()

  beforeEach(() => {
    csrfManager.clearToken()
    fetchMock.mockReset()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('fetches CSRF once and attaches X-CSRF-TOKEN with same-origin credentials on mutating requests', async () => {
    fetchMock
      .mockResolvedValueOnce(jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'token-1' }))
      .mockResolvedValueOnce(jsonResponse({ ok: true }))
      .mockResolvedValueOnce(jsonResponse({ ok: true }))

    await apiRequest('/bookings/preview', { method: 'POST', body: { tripId: 't1' } })
    await apiRequest('/bookings', { method: 'POST', body: { tripId: 't1' } })

    expect(fetchMock).toHaveBeenCalledTimes(3)
    expect(fetchMock.mock.calls[0][0]).toBe('/api/session/csrf')
    expect(fetchMock.mock.calls[1][0]).toBe('/api/v1/bookings/preview')
    expect(fetchMock.mock.calls[1][1]).toMatchObject({
      method: 'POST',
      credentials: 'same-origin',
      headers: expect.objectContaining({
        'X-CSRF-TOKEN': 'token-1',
        'Content-Type': 'application/json',
      }),
    })
    expect(fetchMock.mock.calls[2][1]).toMatchObject({
      headers: expect.objectContaining({ 'X-CSRF-TOKEN': 'token-1' }),
    })
  })

  it('retries once on 403 only when error code indicates CSRF and token rotates', async () => {
    fetchMock
      .mockResolvedValueOnce(jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'stale-token' }))
      .mockResolvedValueOnce(jsonResponse({ code: 'CSRF_INVALID', message: 'Invalid CSRF token', fieldErrors: [] }, 403))
      .mockResolvedValueOnce(jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'fresh-token' }))
      .mockResolvedValueOnce(jsonResponse({ bookingId: 'b-1' }, 201))

    const result = await apiRequest<{ bookingId: string }>('/bookings', {
      method: 'POST',
      body: { tripId: 't1' },
    })

    expect(result).toEqual({ bookingId: 'b-1' })
    expect(fetchMock).toHaveBeenCalledTimes(4)
    expect(fetchMock.mock.calls[3][1]).toMatchObject({
      headers: expect.objectContaining({ 'X-CSRF-TOKEN': 'fresh-token' }),
    })
  })

  it('fails fast on 403 ACCESS_DENIED without refreshing CSRF or retrying', async () => {
    fetchMock
      .mockResolvedValueOnce(jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'valid-token' }))
      .mockResolvedValueOnce(jsonResponse({ code: 'ACCESS_DENIED', message: 'Role denied', fieldErrors: [] }, 403))

    let caught: unknown
    try {
      await apiRequest('/bookings', { method: 'POST', body: {} })
    } catch (error) {
      caught = error
    }

    expect(caught).toBeInstanceOf(ApiClientError)
    const apiErr = caught as ApiClientError
    expect(apiErr.status).toBe(403)
    expect(apiErr.kind).toBe('forbidden')
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })

  it('distinguishes 401 unauthenticated and notifies unauthorized subscribers', async () => {
    const onUnauthorized = vi.fn()
    const unsubscribe = subscribeUnauthorized(onUnauthorized)

    fetchMock.mockResolvedValueOnce(
      jsonResponse({ code: 'UNAUTHENTICATED', message: 'Authentication is required.', fieldErrors: [] }, 401),
    )

    let caught: unknown
    try {
      await apiRequest('/bookings/mine', { method: 'GET' })
    } catch (error) {
      caught = error
    } finally {
      unsubscribe()
    }

    expect(caught).toBeInstanceOf(ApiClientError)
    expect((caught as ApiClientError).status).toBe(401)
    expect((caught as ApiClientError).kind).toBe('unauthenticated')
    expect(onUnauthorized).toHaveBeenCalledTimes(1)
  })

  it('does not abort concurrent ensureToken callers when the first caller aborts', async () => {
    let resolveCsrf!: (res: Response) => void
    fetchMock.mockImplementationOnce(
      () =>
        new Promise<Response>(resolve => {
          resolveCsrf = resolve
        }),
    )

    const controller1 = new AbortController()
    const controller2 = new AbortController()
    const p1 = csrfManager.ensureToken(controller1.signal)
    const p2 = csrfManager.ensureToken(controller2.signal)

    controller1.abort()
    await expect(p1).rejects.toMatchObject({ name: 'AbortError' })

    resolveCsrf(jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'shared-token' }))
    await expect(p2).resolves.toEqual({ headerName: 'X-CSRF-TOKEN', token: 'shared-token' })
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('prevents an in-flight CSRF fetch from repopulating cache after clearToken()', async () => {
    let resolveStale!: (res: Response) => void
    fetchMock.mockImplementationOnce(
      () =>
        new Promise<Response>(resolve => {
          resolveStale = resolve
        }),
    )

    const pending = csrfManager.ensureToken()
    csrfManager.clearToken()

    resolveStale(jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'stale-token' }))
    await pending

    expect(csrfManager.getCachedToken()).toBeNull()
  })

  it('coalesces concurrent 403 CSRF refreshes without aborting either caller', async () => {
    // Seed initial stale token.
    fetchMock.mockResolvedValueOnce(jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'stale-token' }))
    await csrfManager.ensureToken()

    let csrfRefreshCalls = 0
    let resolveRefresh!: (res: Response) => void
    const refreshPromise = new Promise<Response>(resolve => {
      resolveRefresh = resolve
    })

    fetchMock.mockImplementation(async (input: string, init?: RequestInit) => {
      const headers = (init?.headers ?? {}) as Record<string, string>
      if (input === '/api/session/csrf') {
        csrfRefreshCalls += 1
        return refreshPromise
      }
      if (headers['X-CSRF-TOKEN'] === 'stale-token') {
        return jsonResponse({ code: 'CSRF_INVALID', message: 'Expired CSRF', fieldErrors: [] }, 403)
      }
      return jsonResponse({ ok: input, tokenUsed: headers['X-CSRF-TOKEN'] })
    })

    const reqA = apiRequest<{ ok: string; tokenUsed: string }>('/bookings/preview', { method: 'POST', body: { a: 1 } })
    const reqB = apiRequest<{ ok: string; tokenUsed: string }>('/bookings', { method: 'POST', body: { b: 2 } })

    // Allow both requests to hit 403 and enter refreshToken(..., 'stale-token').
    await new Promise(resolve => setTimeout(resolve, 0))
    resolveRefresh(jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'fresh-token' }))

    const [resA, resB] = await Promise.all([reqA, reqB])
    expect(csrfRefreshCalls).toBe(1)
    expect(resA.tokenUsed).toBe('fresh-token')
    expect(resB.tokenUsed).toBe('fresh-token')
  })
})
