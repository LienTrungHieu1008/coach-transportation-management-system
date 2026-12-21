import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import App from '../../App'
import { csrfManager } from '../../shared/api/httpClient'
import { availability, details, page, response, stops } from '../../test/journeyFixtures'

const passengerUser = {
  accountId: '00000000-0000-0000-0000-000000000101',
  fullName: 'Nguyễn Văn A',
  role: 'PASSENGER' as const,
}

const staffUser = {
  accountId: '00000000-0000-0000-0000-000000000202',
  fullName: 'Nhân Viên B',
  role: 'STAFF' as const,
}

const previewPayload = {
  tripId: availability.tripId,
  fromStopId: availability.fromStopId,
  toStopId: availability.toStopId,
  boardingTime: details.selectedSegment!.boardingTime!,
  alightingTime: details.selectedSegment!.alightingTime!,
  contactFullName: passengerUser.fullName,
  contactEmail: 'a@example.com',
  contactPhone: '0909000111',
  seats: [
    {
      physicalSeatId: availability.layout.seats[0].physicalSeatId,
      label: 'A1',
      travellerName: passengerUser.fullName,
      fareAmountVnd: 100000,
    },
  ],
  totalAmountVnd: 100000,
  serverTime: '2026-11-20T01:05:00Z',
}

const bookingPayload = {
  bookingId: '00000000-0000-0000-0000-000000000999',
  bookingReference: 'BK-20261120-001',
  status: 'Pending' as const,
  totalAmountVnd: 100000,
  serverTime: '2026-11-20T01:05:05Z',
  expiresAt: '2026-11-20T01:15:05Z',
}

async function navigateToSeatsAndPickA1() {
  const fromInput = screen.getByLabelText<HTMLInputElement>('Điểm xuất phát')
  await waitFor(() => expect(fromInput.disabled).toBe(false))
  fireEvent.focus(fromInput)
  fireEvent.mouseDown(await screen.findByRole('option', { name: new RegExp(stops[0].name) }))

  const toInput = screen.getByLabelText<HTMLInputElement>('Điểm trả')
  fireEvent.focus(toInput)
  fireEvent.mouseDown(await screen.findByRole('option', { name: new RegExp(stops[1].name) }))

  fireEvent.change(screen.getByLabelText('Ngày lên xe'), { target: { value: '2026-11-20' } })
  fireEvent.submit(fromInput.closest('form')!)

  fireEvent.click(await screen.findByRole('button', { name: /Xem chi tiết/ }))
  fireEvent.click(await screen.findByRole('button', { name: /Xem tình trạng ghế/ }))

  const pickA1 = await screen.findByRole('button', { name: 'Chọn ghế A1' })
  fireEvent.click(pickA1)
  fireEvent.click(screen.getByRole('button', { name: /Tiếp tục giữ ghế/ }))
}

describe('P07 → P08 seat-to-hold handoff with session, CSRF, and role guard', () => {
  const fetcher = vi.fn()

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date(details.serverTime))
    window.history.replaceState(null, '', '#home')
    csrfManager.clearToken()
    fetcher.mockReset()
    vi.stubGlobal('fetch', fetcher)
  })

  afterEach(() => {
    vi.useRealTimers()
    vi.unstubAllGlobals()
  })

  it('preserves picked seat through 401 login redirect and completes P08 two-step hold with CSRF', async () => {
    let csrfCounter = 0
    let loggedIn = false

    fetcher.mockImplementation(async (input: string, init?: RequestInit) => {
      const url = new URL(input, 'http://localhost')
      if (url.pathname === '/api/session/csrf') {
        csrfCounter += 1
        return response({ headerName: 'X-CSRF-TOKEN', token: `csrf-${csrfCounter}` })
      }
      if (url.pathname === '/api/v1/auth/session') {
        return loggedIn
          ? response(passengerUser)
          : response({ code: 'UNAUTHENTICATED', message: 'Auth required', fieldErrors: [] }, 401)
      }
      if (url.pathname === '/api/v1/auth/login') {
        loggedIn = true
        return response(passengerUser)
      }
      if (url.pathname === '/api/v1/stops') return response({ items: stops, serverTime: details.serverTime })
      if (url.pathname === '/api/v1/trips') return response(page)
      if (url.pathname.endsWith('/seat-availability')) return response(availability)
      if (url.pathname === '/api/v1/bookings/preview') {
        const headers = init?.headers as Record<string, string>
        expect(headers['X-CSRF-TOKEN']).toBe('csrf-2')
        return response(previewPayload)
      }
      if (url.pathname === '/api/v1/bookings') {
        const body = JSON.parse(String(init?.body)) as { expectedTotalAmountVnd: number }
        expect(body.expectedTotalAmountVnd).toBe(100000)
        return response(bookingPayload, 201)
      }
      return response(details)
    })

    render(<App />)
    await navigateToSeatsAndPickA1()

    // Guest is prompted by RouteGuard (401) before entering booking-hold.
    expect(await screen.findByRole('heading', { name: 'Đăng nhập để giữ ghế' })).toBeTruthy()
    fireEvent.click(screen.getByRole('button', { name: 'Đăng nhập để tiếp tục' }))

    fireEvent.change(await screen.findByLabelText('Email'), { target: { value: 'a@example.com' } })
    fireEvent.change(screen.getByLabelText('Mật khẩu'), { target: { value: 'secret123' } })
    fireEvent.submit(screen.getByLabelText('Email').closest('form')!)

    // Automatically returns to booking-hold with seat A1 preserved and traveller prefilled.
    const travellerInput = await screen.findByLabelText<HTMLInputElement>(/Hành khách ghế A1/)
    await waitFor(() => expect(travellerInput.value).toBe(passengerUser.fullName))

    fireEvent.change(travellerInput, { target: { value: '' } })
    expect(travellerInput.value).toBe('')
    fireEvent.change(travellerInput, { target: { value: 'Trần Minh' } })
    expect(travellerInput.value).toBe('Trần Minh')

    // Step 1: Preview
    fireEvent.click(screen.getByRole('button', { name: /Xem lại & tính giá/ }))
    expect(await screen.findByRole('heading', { name: 'Tóm tắt trước khi giữ ghế' })).toBeTruthy()

    // Step 2: Confirm
    fireEvent.click(screen.getByRole('button', { name: /Xác nhận giữ ghế/ }))
    expect(await screen.findByRole('heading', { name: /BK-20261120-001/ })).toBeTruthy()
  }, 15000)

  it('handles 409 PRICE_CHANGED and 409 SEAT_CONFLICT cleanly on confirm', async () => {
    let previewCalls = 0
    let confirmCalls = 0
    const confirmedExpectedTotals: number[] = []

    fetcher.mockImplementation(async (input: string, init?: RequestInit) => {
      const url = new URL(input, 'http://localhost')
      if (url.pathname === '/api/session/csrf') return response({ headerName: 'X-CSRF-TOKEN', token: 'csrf-1' })
      if (url.pathname === '/api/v1/auth/session') return response(passengerUser)
      if (url.pathname === '/api/v1/stops') return response({ items: stops, serverTime: details.serverTime })
      if (url.pathname === '/api/v1/trips') return response(page)
      if (url.pathname.endsWith('/seat-availability')) return response(availability)
      if (url.pathname === '/api/v1/bookings/preview') {
        previewCalls += 1
        if (previewCalls === 1) {
          return response(previewPayload)
        }
        return response({
          ...previewPayload,
          seats: [{ ...previewPayload.seats[0], fareAmountVnd: 120000 }],
          totalAmountVnd: 120000,
        })
      }
      if (url.pathname === '/api/v1/bookings') {
        const body = JSON.parse(String(init?.body)) as { expectedTotalAmountVnd: number }
        confirmedExpectedTotals.push(body.expectedTotalAmountVnd)
        confirmCalls += 1
        if (confirmCalls === 1) {
          return response({ code: 'PRICE_CHANGED', message: 'Price changed', fieldErrors: [] }, 409)
        }
        return response({ code: 'SEAT_CONFLICT', message: 'Seat taken', fieldErrors: [] }, 409)
      }
      return response(details)
    })

    render(<App />)
    await navigateToSeatsAndPickA1()

    await screen.findByLabelText(/Hành khách ghế A1/)
    fireEvent.click(screen.getByRole('button', { name: /Xem lại & tính giá/ }))
    await screen.findByRole('heading', { name: 'Tóm tắt trước khi giữ ghế' })
    expect(screen.getAllByText(/100\.000/).length).toBeGreaterThan(0)

    fireEvent.click(screen.getByRole('button', { name: /Xác nhận giữ ghế/ }))
    expect(await screen.findByRole('heading', { name: 'Giá vé vừa thay đổi' })).toBeTruthy()

    fireEvent.click(screen.getByRole('button', { name: 'Xem lại giá mới' }))
    await screen.findByRole('heading', { name: 'Tóm tắt trước khi giữ ghế' })
    expect(screen.getAllByText(/120\.000/).length).toBeGreaterThan(0)
    expect(screen.queryByText(/100\.000/)).toBeNull()

    fireEvent.click(screen.getByRole('button', { name: /Xác nhận giữ ghế/ }))
    expect(await screen.findByRole('heading', { name: 'Ghế bạn chọn vừa có người giữ' })).toBeTruthy()
    expect(confirmedExpectedTotals).toEqual([100000, 120000])

    fireEvent.click(screen.getByRole('button', { name: 'Quay lại chọn ghế khác' }))
    expect(await screen.findByRole('heading', { name: 'Tình trạng ghế theo chặng' })).toBeTruthy()
  })

  it('blocks STAFF role on booking-hold with 403 access denied', async () => {
    fetcher.mockImplementation(async (input: string) => {
      const url = new URL(input, 'http://localhost')
      if (url.pathname === '/api/v1/auth/session') return response(staffUser)
      if (url.pathname === '/api/v1/stops') return response({ items: stops, serverTime: details.serverTime })
      if (url.pathname === '/api/v1/trips') return response(page)
      if (url.pathname.endsWith('/seat-availability')) return response(availability)
      return response(details)
    })

    render(<App />)
    await navigateToSeatsAndPickA1()

    expect(await screen.findByRole('heading', { name: 'Không có quyền truy cập' })).toBeTruthy()
    expect(screen.getByText('403')).toBeTruthy()
  })

  it('shows retryable system error in RouteGuard when session restore fails with 503', async () => {
    fetcher.mockImplementation(async (input: string) => {
      const url = new URL(input, 'http://localhost')
      if (url.pathname === '/api/v1/auth/session') {
        return response({ code: 'SERVICE_UNAVAILABLE', message: 'Auth service down', fieldErrors: [] }, 503)
      }
      if (url.pathname === '/api/v1/stops') return response({ items: stops, serverTime: details.serverTime })
      if (url.pathname === '/api/v1/trips') return response(page)
      if (url.pathname.endsWith('/seat-availability')) return response(availability)
      return response(details)
    })

    render(<App />)
    await navigateToSeatsAndPickA1()

    expect(await screen.findByRole('heading', { name: 'Không thể xác minh phiên đăng nhập' })).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Thử lại' })).toBeTruthy()
    expect(screen.queryByRole('button', { name: 'Đăng nhập để tiếp tục' })).toBeNull()
  })

  it('replaces URL hash back to #home when landing on #details without journey state', async () => {
    window.history.replaceState(null, '', '#details')
    fetcher.mockImplementation(async (input: string) => {
      const url = new URL(input, 'http://localhost')
      if (url.pathname === '/api/v1/auth/session') {
        return response({ code: 'UNAUTHENTICATED', message: 'No session', fieldErrors: [] }, 401)
      }
      if (url.pathname === '/api/v1/stops') return response({ items: stops, serverTime: details.serverTime })
      return response(details)
    })

    render(<App />)
    const fromInput = screen.getByLabelText<HTMLInputElement>('Điểm xuất phát')
    await waitFor(() => expect(fromInput.disabled).toBe(false))
    await waitFor(() => expect(window.location.hash).toBe('#home'))
  })

  it('returns home on logout and clears protected state before another account signs in', async () => {
    const passengerB = {
      accountId: '00000000-0000-0000-0000-000000000303',
      fullName: 'Trần Thị B',
      role: 'PASSENGER' as const,
    }
    let currentUser: typeof passengerUser | null = passengerUser

    fetcher.mockImplementation(async (input: string) => {
      const url = new URL(input, 'http://localhost')
      if (url.pathname === '/api/session/csrf') return response({ headerName: 'X-CSRF-TOKEN', token: 'csrf-1' })
      if (url.pathname === '/api/v1/auth/session') {
        return currentUser
          ? response(currentUser)
          : response({ code: 'UNAUTHENTICATED', message: 'No session', fieldErrors: [] }, 401)
      }
      if (url.pathname === '/api/v1/auth/logout') {
        currentUser = null
        return new Response(null, { status: 204 })
      }
      if (url.pathname === '/api/v1/auth/login') {
        currentUser = passengerB
        return response(passengerB)
      }
      if (url.pathname === '/api/v1/stops') return response({ items: stops, serverTime: details.serverTime })
      if (url.pathname === '/api/v1/trips') return response(page)
      if (url.pathname.endsWith('/seat-availability')) return response(availability)
      if (url.pathname === '/api/v1/bookings/preview') return response(previewPayload)
      if (url.pathname === '/api/v1/bookings') return response(bookingPayload, 201)
      return response(details)
    })

    render(<App />)
    await navigateToSeatsAndPickA1()

    await screen.findByLabelText(/Hành khách ghế A1/)
    fireEvent.click(screen.getByRole('button', { name: /Xem lại & tính giá/ }))
    await screen.findByRole('heading', { name: 'Tóm tắt trước khi giữ ghế' })
    fireEvent.click(screen.getByRole('button', { name: /Xác nhận giữ ghế/ }))
    expect(await screen.findByRole('heading', { name: /BK-20261120-001/ })).toBeTruthy()

    fireEvent.click(await screen.findByRole('button', { name: 'Tài khoản' }))
    fireEvent.click(screen.getByRole('button', { name: 'Đăng xuất' }))
    await waitFor(() => expect(window.location.hash).toBe('#home'))
    expect(screen.queryByText(/BK-20261120-001/)).toBeNull()
    expect(screen.queryByText(passengerUser.fullName, { exact: false })).toBeNull()
    expect(screen.getByText('Bạn đã đăng xuất khỏi hệ thống.')).toBeTruthy()

    window.history.replaceState(null, '', '#booking-hold')
    fireEvent(window, new HashChangeEvent('hashchange'))
    expect(await screen.findByRole('heading', { name: 'Đăng nhập để giữ ghế' })).toBeTruthy()
    expect(screen.queryByText('Bạn đã đăng xuất khỏi hệ thống.')).toBeNull()

    // Returning to #home keeps the dismissed logout notice hidden.
    fireEvent.click(screen.getByRole('button', { name: 'Về trang tìm chuyến' }))
    await waitFor(() => expect(window.location.hash).toBe('#home'))
    expect(screen.queryByText('Bạn đã đăng xuất khỏi hệ thống.')).toBeNull()

    window.history.replaceState(null, '', '#booking-hold')
    fireEvent(window, new HashChangeEvent('hashchange'))
    expect(await screen.findByRole('heading', { name: 'Đăng nhập để giữ ghế' })).toBeTruthy()

    // Account B logs in -> automatically returns to booking-hold, must NOT see Account A's booking.
    fireEvent.click(screen.getByRole('button', { name: 'Đăng nhập để tiếp tục' }))
    fireEvent.change(await screen.findByLabelText('Email'), { target: { value: 'b@example.com' } })
    fireEvent.change(screen.getByLabelText('Mật khẩu'), { target: { value: 'secret123' } })
    fireEvent.submit(screen.getByLabelText('Email').closest('form')!)

    expect(await screen.findByRole('heading', { name: 'Chưa có ghế nào được chọn' })).toBeTruthy()
    expect(screen.queryByText(/BK-20261120-001/)).toBeNull()
  })

  it('displays an alert when logout fails instead of leaving an unhandled rejection', async () => {
    fetcher.mockImplementation(async (input: string) => {
      const url = new URL(input, 'http://localhost')
      if (url.pathname === '/api/session/csrf') return response({ headerName: 'X-CSRF-TOKEN', token: 'csrf-1' })
      if (url.pathname === '/api/v1/auth/session') return response(passengerUser)
      if (url.pathname === '/api/v1/auth/logout') {
        return response({ code: 'INTERNAL_ERROR', message: 'Không thể hủy phiên', fieldErrors: [] }, 500)
      }
      if (url.pathname === '/api/v1/stops') return response({ items: stops, serverTime: details.serverTime })
      return response(details)
    })

    render(<App />)
    fireEvent.click(await screen.findByRole('button', { name: 'Tài khoản' }))
    fireEvent.click(screen.getByRole('button', { name: 'Đăng xuất' }))
    const alert = await screen.findByRole('alert')
    expect(alert.textContent).toContain('Đăng xuất thất bại')
    expect(alert.textContent).toContain('Không thể hủy phiên')
  })
})
