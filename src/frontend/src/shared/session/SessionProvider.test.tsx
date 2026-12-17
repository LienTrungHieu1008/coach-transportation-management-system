import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { apiRequest, csrfManager } from '../api/httpClient'
import { SessionProvider } from './SessionProvider'
import { useSession } from './sessionContext'

function jsonResponse(body: unknown, status = 200) {
  return new Response(body === undefined ? null : JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

function SessionProbe() {
  const session = useSession()
  return (
    <div>
      <span data-testid="status">{session.status}</span>
      <span data-testid="user">{session.user ? `${session.user.fullName}:${session.user.role}` : 'none'}</span>
      <span data-testid="restore-error">{session.restoreError ?? ''}</span>
      <span data-testid="notice">{session.notice?.message ?? ''}</span>
      <button
        type="button"
        onClick={() => {
          void session.refreshSession()
        }}
      >
        Retry Restore
      </button>
      <button
        type="button"
        onClick={() => {
          void session.login({ email: 'alice@example.com', password: 'secret' })
        }}
      >
        Do Login
      </button>
      <button
        type="button"
        onClick={() => {
          void session.logout()
        }}
      >
        Do Logout
      </button>
      <button
        type="button"
        onClick={() => {
          void session.syncSession()
        }}
      >
        Sync Session
      </button>
    </div>
  )
}

describe('SessionProvider', () => {
  const fetchMock = vi.fn()

  beforeEach(() => {
    csrfManager.clearToken()
    fetchMock.mockReset()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('restores authenticated session on mount', async () => {
    fetchMock.mockResolvedValueOnce(
      jsonResponse({ accountId: 'acc-1', fullName: 'Nguyen An', role: 'PASSENGER' }),
    )

    render(
      <SessionProvider>
        <SessionProbe />
      </SessionProvider>,
    )

    await waitFor(() => expect(screen.getByTestId('status').textContent).toBe('authenticated'))
    expect(screen.getByTestId('user').textContent).toBe('Nguyen An:PASSENGER')
  })

  it('logs in, refreshes CSRF token, and clears session with refreshed CSRF on logout', async () => {
    fetchMock
      // Initial GET /api/v1/auth/session -> 401 anonymous
      .mockResolvedValueOnce(jsonResponse({ code: 'UNAUTHENTICATED', message: 'No session', fieldErrors: [] }, 401))
      // Login ensures CSRF
      .mockResolvedValueOnce(jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'csrf-anon' }))
      // POST /api/v1/auth/login
      .mockResolvedValueOnce(jsonResponse({ accountId: 'acc-2', fullName: 'Tran Binh', role: 'STAFF' }))
      // Refresh CSRF after login
      .mockResolvedValueOnce(jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'csrf-auth' }))
      // POST /api/v1/auth/logout -> 204
      .mockResolvedValueOnce(new Response(null, { status: 204 }))
      // Refresh CSRF after logout
      .mockResolvedValueOnce(jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'csrf-post-logout' }))

    render(
      <SessionProvider>
        <SessionProbe />
      </SessionProvider>,
    )

    await waitFor(() => expect(screen.getByTestId('status').textContent).toBe('anonymous'))

    fireEvent.click(screen.getByRole('button', { name: 'Do Login' }))
    await waitFor(() => expect(screen.getByTestId('user').textContent).toBe('Tran Binh:STAFF'))
    expect(csrfManager.getCachedToken()?.token).toBe('csrf-auth')

    fireEvent.click(screen.getByRole('button', { name: 'Do Logout' }))
    await waitFor(() => expect(screen.getByTestId('status').textContent).toBe('anonymous'))
    expect(csrfManager.getCachedToken()?.token).toBe('csrf-post-logout')
  })

  it('clears authenticated state and shows expiry notice when a protected API returns 401', async () => {
    fetchMock.mockResolvedValueOnce(
      jsonResponse({ code: 'UNAUTHENTICATED', message: 'Expired', fieldErrors: [] }, 401),
    )

    render(
      <SessionProvider
        skipInitialRestore
        initialUser={{ accountId: 'acc-1', fullName: 'Nguyen An', role: 'PASSENGER' }}
      >
        <SessionProbe />
      </SessionProvider>,
    )

    expect(screen.getByTestId('status').textContent).toBe('authenticated')

    await act(async () => {
      await expect(apiRequest('/bookings/mine')).rejects.toThrow()
    })

    await waitFor(() => expect(screen.getByTestId('status').textContent).toBe('anonymous'))
    expect(screen.getByTestId('notice').textContent).toContain('hết hạn')
  })

  it('keeps error status on 404/503/network failure instead of coercing to anonymous and supports retry', async () => {
    fetchMock
      .mockResolvedValueOnce(jsonResponse({ code: 'NOT_FOUND', message: 'Session endpoint missing', fieldErrors: [] }, 404))
      .mockRejectedValueOnce(new TypeError('Failed to fetch'))
      .mockResolvedValueOnce(jsonResponse({ accountId: 'acc-9', fullName: 'Le Cuong', role: 'PASSENGER' }))

    render(
      <SessionProvider>
        <SessionProbe />
      </SessionProvider>,
    )

    await waitFor(() => expect(screen.getByTestId('status').textContent).toBe('error'))
    expect(screen.getByTestId('restore-error').textContent).toContain('Session endpoint missing')

    fireEvent.click(screen.getByRole('button', { name: 'Retry Restore' }))
    await waitFor(() => expect(screen.getByTestId('status').textContent).toBe('error'))
    expect(screen.getByTestId('restore-error').textContent).toContain('Không thể kết nối')

    fireEvent.click(screen.getByRole('button', { name: 'Retry Restore' }))
    await waitFor(() => expect(screen.getByTestId('status').textContent).toBe('authenticated'))
    expect(screen.getByTestId('user').textContent).toBe('Le Cuong:PASSENGER')
  })

  it('ignores a stale 401 from a request started before a newer login', async () => {
    let resolveStale401!: (res: Response) => void
    const staleRequestPromise = new Promise<Response>(resolve => {
      resolveStale401 = resolve
    })

    fetchMock
      // 1. Stale protected request starts before login
      .mockImplementationOnce(() => staleRequestPromise)
      // 2. Login CSRF + login POST + post-login CSRF refresh
      .mockResolvedValueOnce(jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'csrf-1' }))
      .mockResolvedValueOnce(jsonResponse({ accountId: 'acc-new', fullName: 'New User', role: 'PASSENGER' }))
      .mockResolvedValueOnce(jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'csrf-2' }))

    render(
      <SessionProvider skipInitialRestore initialUser={null}>
        <SessionProbe />
      </SessionProvider>,
    )

    // Start request while anonymous (old session epoch).
    const staleCall = apiRequest('/bookings/mine').catch(() => 'rejected')

    // User logs in before the stale request finishes.
    fireEvent.click(screen.getByRole('button', { name: 'Do Login' }))
    await waitFor(() => expect(screen.getByTestId('user').textContent).toBe('New User:PASSENGER'))

    // Now the stale request resolves with 401 -> must NOT wipe the new session.
    await act(async () => {
      resolveStale401(jsonResponse({ code: 'UNAUTHENTICATED', message: 'Old session', fieldErrors: [] }, 401))
      await staleCall
    })

    expect(screen.getByTestId('status').textContent).toBe('authenticated')
    expect(screen.getByTestId('user').textContent).toBe('New User:PASSENGER')
    expect(screen.getByTestId('notice').textContent).toBe('')
  })

  it('ignores out-of-order older syncSession response when a newer syncSession already completed', async () => {
    let resolveFirst!: (res: Response) => void
    let resolveSecond!: (res: Response) => void
    fetchMock
      .mockImplementationOnce(() => new Promise<Response>(resolve => { resolveFirst = resolve }))
      .mockImplementationOnce(() => new Promise<Response>(resolve => { resolveSecond = resolve }))

    render(
      <SessionProvider
        skipInitialRestore
        initialUser={{ accountId: 'acc-1', fullName: 'Staff User', role: 'STAFF' }}
      >
        <SessionProbe />
      </SessionProvider>,
    )

    fireEvent.click(screen.getByRole('button', { name: 'Sync Session' }))
    fireEvent.click(screen.getByRole('button', { name: 'Sync Session' }))

    await act(async () => {
      resolveSecond(jsonResponse({ accountId: 'acc-1', fullName: 'Staff User', role: 'PASSENGER' }))
    })
    await waitFor(() => expect(screen.getByTestId('user').textContent).toBe('Staff User:PASSENGER'))

    await act(async () => {
      resolveFirst(jsonResponse({ accountId: 'acc-1', fullName: 'Staff User', role: 'STAFF' }))
    })
    expect(screen.getByTestId('user').textContent).toBe('Staff User:PASSENGER')
    expect(screen.getByTestId('status').textContent).toBe('authenticated')
  })

  it('does not allow a pending syncSession started before 401 expiration to restore authenticated state', async () => {
    let resolvePendingSync!: (res: Response) => void
    fetchMock
      .mockImplementationOnce(() => new Promise<Response>(resolve => { resolvePendingSync = resolve }))
      .mockResolvedValueOnce(jsonResponse({ code: 'UNAUTHENTICATED', message: 'Expired', fieldErrors: [] }, 401))

    render(
      <SessionProvider
        skipInitialRestore
        initialUser={{ accountId: 'acc-1', fullName: 'Staff User', role: 'STAFF' }}
      >
        <SessionProbe />
      </SessionProvider>,
    )

    fireEvent.click(screen.getByRole('button', { name: 'Sync Session' }))

    await act(async () => {
      await expect(apiRequest('/bookings/mine')).rejects.toThrow()
    })
    await waitFor(() => expect(screen.getByTestId('status').textContent).toBe('anonymous'))
    expect(screen.getByTestId('user').textContent).toBe('none')

    await act(async () => {
      resolvePendingSync(jsonResponse({ accountId: 'acc-1', fullName: 'Staff User', role: 'STAFF' }))
    })
    expect(screen.getByTestId('status').textContent).toBe('anonymous')
    expect(screen.getByTestId('user').textContent).toBe('none')
    expect(screen.getByTestId('notice').textContent).toContain('hết hạn')
  })
})
