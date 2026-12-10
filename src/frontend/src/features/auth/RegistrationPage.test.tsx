import { fireEvent, render, screen } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'
import App from '../../App'
import { csrfManager } from '../../shared/api/httpClient'
import { response, stops } from '../../test/journeyFixtures'

const fetcher = vi.fn()
const registration = {
  fullName: 'Nguyễn Văn An',
  email: 'an@example.invalid',
  phone: '0900000001',
  password: 'test-password',
  confirmPassword: 'test-password',
}

beforeEach(() => {
  window.history.replaceState(null, '', '#login')
  csrfManager.clearToken()
  fetcher.mockReset()
  vi.stubGlobal('fetch', fetcher)
})

function mockRegistration(result: Response) {
  fetcher.mockImplementation(async (path: string) => {
    if (path === '/api/v1/auth/session') {
      return response({ code: 'UNAUTHENTICATED', message: 'No session', fieldErrors: [] }, 401)
    }
    if (path === '/api/v1/stops') {
      return response({ items: stops, serverTime: '2026-12-10T01:00:00Z' })
    }
    if (path === '/api/session/csrf') {
      return response({ headerName: 'X-CSRF-TOKEN', token: 'guest-csrf' })
    }
    if (path === '/api/v1/auth/register') return result
    throw new Error('Unexpected request: ' + path)
  })
}

async function submitRegistration() {
  render(<App />)
  fireEvent.click(await screen.findByRole('button', { name: 'Đăng ký tài khoản' }))
  fireEvent.change(screen.getByLabelText('Họ và tên'), { target: { value: registration.fullName } })
  fireEvent.change(screen.getByLabelText('Email'), { target: { value: registration.email } })
  fireEvent.change(screen.getByLabelText('Số điện thoại'), { target: { value: registration.phone } })
  fireEvent.change(screen.getByLabelText('Mật khẩu', { exact: true }), {
    target: { value: registration.password },
  })
  fireEvent.change(screen.getByLabelText('Xác nhận mật khẩu'), {
    target: { value: registration.confirmPassword },
  })
  fireEvent.click(screen.getByRole('button', { name: 'Đăng ký' }))
}

it('uses guest CSRF and goes to login after creating a Passenger account', async () => {
  mockRegistration(new Response(null, { status: 201 }))
  await submitRegistration()

  await screen.findByRole('heading', { name: 'Đăng nhập tài khoản' })
  expect(screen.getByText('Đăng ký thành công. Bạn có thể đăng nhập.')).toBeTruthy()
  expect(window.location.hash).toBe('#login')
  const request = fetcher.mock.calls.find(([path]) => path === '/api/v1/auth/register')?.[1]
  expect(request?.method).toBe('POST')
  expect(new Headers(request?.headers).get('X-CSRF-TOKEN')).toBe('guest-csrf')
  expect(JSON.parse(String(request?.body))).toEqual(registration)
  expect(fetcher.mock.calls.some(([path]) => path === '/api/v1/auth/login')).toBe(false)
})

it('shows the duplicate email error at the email field and stays on registration', async () => {
  mockRegistration(new Response(JSON.stringify({
    code: 'EMAIL_ALREADY_REGISTERED',
    message: 'Email đã được đăng ký.',
    fieldErrors: [{ field: 'email', message: 'Dùng email khác hoặc đăng nhập.' }],
  }), { status: 409 }))
  await submitRegistration()

  const message = await screen.findByText('Dùng email khác hoặc đăng nhập.')
  const email = screen.getByLabelText('Email')
  expect(email.getAttribute('aria-invalid')).toBe('true')
  expect(email.getAttribute('aria-describedby')).toBe(message.id)
  expect(window.location.hash).toBe('#register')
})
