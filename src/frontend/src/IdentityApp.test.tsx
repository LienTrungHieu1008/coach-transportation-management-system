import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import App from './App'
import { response } from './test/journeyFixtures'

const account = { accountId: 'e63a90ad-3689-4e41-b670-2a9110a816ee', fullName: 'P02 Demo', role: 'STAFF' }

afterEach(() => vi.unstubAllGlobals())

it('submits credentials with CSRF and refreshes the token after login', async () => {
  const fetcher = vi.fn(async (path: string, options?: RequestInit) => {
    if (path === '/api/v1/auth/session') return response({}, 401)
    if (path === '/api/session/csrf') return response({ headerName: 'X-CSRF-TOKEN', token: 'token-value' })
    if (path === '/api/v1/auth/login' && options?.method === 'POST') return response(account)
    return response({}, 404)
  })
  vi.stubGlobal('fetch', fetcher)
  render(<App />)

  fireEvent.click(await screen.findByRole('button', { name: 'Đăng nhập' }))
  const form = screen.getByRole('form', { name: 'Đăng nhập' })
  fireEvent.change(within(form).getByLabelText('Email'), { target: { value: 'p02@example.invalid' } })
  fireEvent.change(within(form).getByLabelText('Mật khẩu'), { target: { value: 'fixture-password' } })
  fireEvent.submit(form)

  expect(await screen.findByText('P02 Demo · Nhân viên')).toBeTruthy()
  expect(fetcher.mock.calls.filter(([path]) => path.includes('/auth/login') || path.includes('/session/csrf'))
    .map(([path]) => path)).toEqual(['/api/session/csrf', '/api/v1/auth/login', '/api/session/csrf'])
  const login = fetcher.mock.calls.find(([path]) => path === '/api/v1/auth/login')?.[1]
  expect(login?.credentials).toBe('same-origin')
  expect(new Headers(login?.headers).get('X-CSRF-TOKEN')).toBe('token-value')
  expect(JSON.parse(String(login?.body))).toEqual({ email: 'p02@example.invalid', password: 'fixture-password' })
})

it('restores the account from the current session when the app opens', async () => {
  const fetcher = vi.fn(async (path: string) => path === '/api/v1/auth/session' ? response(account) : response({}, 404))
  vi.stubGlobal('fetch', fetcher)
  render(<App />)
  expect(await screen.findByText('P02 Demo · Nhân viên')).toBeTruthy()
  expect(screen.queryByRole('button', { name: 'Đăng nhập' })).toBeNull()
})

it('keeps the login form open and shows a generic error for rejected credentials', async () => {
  const fetcher = vi.fn(async (path: string) => path === '/api/session/csrf'
    ? response({ headerName: 'X-CSRF-TOKEN', token: 'token-value' })
    : response({}, 401))
  vi.stubGlobal('fetch', fetcher)
  render(<App />)
  fireEvent.click(await screen.findByRole('button', { name: 'Đăng nhập' }))
  const form = screen.getByRole('form', { name: 'Đăng nhập' })
  fireEvent.change(within(form).getByLabelText('Email'), { target: { value: 'p02@example.invalid' } })
  fireEvent.change(within(form).getByLabelText('Mật khẩu'), { target: { value: 'wrong-password' } })
  fireEvent.submit(form)
  await waitFor(() => expect(within(form).getByRole('alert').textContent).toContain('Không thể đăng nhập'))
  expect(screen.queryByText('P02 Demo · Nhân viên')).toBeNull()
})

it('shows when a temporarily restricted user can retry', async () => {
  const fetcher = vi.fn(async (path: string) => {
    if (path === '/api/session/csrf') return response({ headerName: 'X-CSRF-TOKEN', token: 'token-value' })
    if (path === '/api/v1/auth/login') {
      return { ...response({}, 429), headers: new Headers({ 'Retry-After': '300' }) }
    }
    return response({}, 401)
  })
  vi.stubGlobal('fetch', fetcher)
  render(<App />)
  fireEvent.click(await screen.findByRole('button', { name: 'Đăng nhập' }))
  const form = screen.getByRole('form', { name: 'Đăng nhập' })
  fireEvent.change(within(form).getByLabelText('Email'), { target: { value: 'p02@example.invalid' } })
  fireEvent.change(within(form).getByLabelText('Mật khẩu'), { target: { value: 'wrong-password' } })
  fireEvent.submit(form)
  expect((await within(form).findByRole('alert')).textContent).toContain('thử lại sau 300 giây')
})

it('restores the session if another tab already logged in', async () => {
  let signedIn = false
  const fetcher = vi.fn(async (path: string) => {
    if (path === '/api/v1/auth/session') return signedIn ? response(account) : response({}, 401)
    if (path === '/api/session/csrf') return response({ headerName: 'X-CSRF-TOKEN', token: 'token-value' })
    if (path === '/api/v1/auth/login') return response({ code: 'ALREADY_AUTHENTICATED' }, 409)
    return response({}, 404)
  })
  vi.stubGlobal('fetch', fetcher)
  render(<App />)
  fireEvent.click(await screen.findByRole('button', { name: 'Đăng nhập' }))
  signedIn = true
  const form = screen.getByRole('form', { name: 'Đăng nhập' })
  fireEvent.change(within(form).getByLabelText('Email'), { target: { value: 'p02@example.invalid' } })
  fireEvent.change(within(form).getByLabelText('Mật khẩu'), { target: { value: 'fixture-password' } })
  fireEvent.submit(form)
  expect(await screen.findByText('P02 Demo · Nhân viên')).toBeTruthy()
})
