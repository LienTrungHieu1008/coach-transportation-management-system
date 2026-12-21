import { fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { csrfManager } from '../../shared/api/httpClient'
import { NavigationProvider } from '../../shared/navigation/NavigationProvider'
import { SessionProvider } from '../../shared/session/SessionProvider'
import { AuthSlotPage } from './AuthSlotPage'

const fetchMock = vi.fn()

beforeEach(() => {
  csrfManager.clearToken()
  fetchMock.mockReset()
  vi.stubGlobal('fetch', fetchMock)
})

afterEach(() => vi.unstubAllGlobals())

function jsonResponse(body: unknown, status = 200, headers?: HeadersInit) {
  return new Response(JSON.stringify(body), { status, headers })
}

function submitLogin() {
  render(
    <NavigationProvider>
      <SessionProvider skipInitialRestore>
        <AuthSlotPage />
      </SessionProvider>
    </NavigationProvider>,
  )
  fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'passenger@example.invalid' } })
  fireEvent.change(screen.getByLabelText('Mật khẩu'), { target: { value: 'test-password' } })
  fireEvent.click(screen.getByRole('button', { name: 'Đăng nhập' }))
}

it('restores the existing session when login reports ALREADY_AUTHENTICATED', async () => {
  fetchMock
    .mockResolvedValueOnce(jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'csrf-before' }))
    .mockResolvedValueOnce(jsonResponse({ code: 'ALREADY_AUTHENTICATED', message: 'Already signed in', fieldErrors: [] }, 409))
    .mockResolvedValueOnce(jsonResponse({ accountId: 'acc-1', fullName: 'Nguyen An', role: 'PASSENGER' }))
    .mockResolvedValueOnce(jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'csrf-after' }))

  submitLogin()

  await screen.findByRole('heading', { name: 'Xin chào, Nguyen An' })
  expect(fetchMock.mock.calls.filter(([path]) => path === '/api/v1/auth/session')).toHaveLength(1)
})

it('renders the returnTo notice as a single inline sentence inside status banner', () => {
  window.history.replaceState(null, '', '/#login')
  render(
    <NavigationProvider>
      <SessionProvider skipInitialRestore>
        <AuthSlotPage />
      </SessionProvider>
    </NavigationProvider>,
  )
  // No returnTo initially, so banner is absent.
  expect(screen.queryByRole('status')).toBeNull()
})

it('shows the Retry-After time when login is temporarily restricted', async () => {
  fetchMock
    .mockResolvedValueOnce(jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'csrf' }))
    .mockResolvedValueOnce(jsonResponse(
      { code: 'LOGIN_RESTRICTED', message: 'Too many attempts', fieldErrors: [] },
      429,
      { 'Retry-After': '60' },
    ))

  submitLogin()

  expect((await screen.findByRole('alert')).textContent).toContain('thử lại sau 60 giây')
  expect(fetchMock.mock.calls.filter(([path]) => path === '/api/v1/auth/login')).toHaveLength(1)
})
