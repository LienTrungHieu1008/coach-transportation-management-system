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
    if (path === '/api/v1/auth/register') return result.clone()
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

it.each([
  { status: 400, code: 'INVALID_REGISTRATION_INPUT', message: 'Kiểm tra lại thông tin đăng ký.', fieldErrors: [{ field: 'phone', message: 'Nhập số điện thoại.' }], expected: 'Kiểm tra lại thông tin đăng ký.' },
  { status: 503, code: 'REGISTRATION_UNAVAILABLE', message: 'Chưa thể lưu tài khoản. Vui lòng thử lại sau.', fieldErrors: [], expected: 'Chưa thể lưu tài khoản. Vui lòng thử lại sau.' },
  { status: 403, code: 'CSRF_INVALID', message: 'CSRF token is missing or invalid.', fieldErrors: [], expected: 'Yêu cầu đăng ký bị từ chối (lỗi quyền hoặc mã bảo vệ phiên CSRF).' },
])('shows a localized $status error and preserves registration input', async ({ status, code, message, fieldErrors, expected }) => {
  mockRegistration(new Response(JSON.stringify({ code, message, fieldErrors }), { status }))
  await submitRegistration()
  expect((await screen.findByRole('alert')).textContent).toContain(expected)
  expect(window.location.hash).toBe('#register')
  expect((screen.getByLabelText('Họ và tên') as HTMLInputElement).value).toBe(registration.fullName)
  expect((screen.getByLabelText('Email') as HTMLInputElement).value).toBe(registration.email)
  expect((screen.getByLabelText('Số điện thoại') as HTMLInputElement).value).toBe(registration.phone)
  expect((screen.getByLabelText('Mật khẩu', { exact: true }) as HTMLInputElement).value).toBe(registration.password)
  expect((screen.getByLabelText('Xác nhận mật khẩu') as HTMLInputElement).value).toBe(registration.confirmPassword)
  if (status === 400) expect(screen.getByLabelText('Số điện thoại').getAttribute('aria-invalid')).toBe('true')
})

it('does not return to registration when using header login', async () => {
  mockRegistration(new Response(null, { status: 201 }))
  render(<App />)
  fireEvent.click(await screen.findByRole('button', { name: 'Đăng ký tài khoản' }))
  fireEvent.click(screen.getByRole('button', { name: /^Đăng nhập$/ }))
  await screen.findByRole('heading', { name: 'Đăng nhập tài khoản' })
  expect(screen.queryByText(/Sau khi đăng nhập, bạn sẽ quay lại/)).toBeNull()
})
