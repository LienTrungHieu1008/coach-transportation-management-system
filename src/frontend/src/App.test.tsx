import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import App from './App'
import { vietnamToday } from './features/staff/upcomingDepartures/upcomingDeparturesApi'
import { availability, details, page, response, stops, trip } from './test/journeyFixtures'

const fetcher = vi.fn()
beforeEach(() => {
  window.history.replaceState(null, '', '/')
  // Keep the browser date aligned with the fixed journey fixtures.
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date(details.serverTime))
  fetcher.mockReset().mockImplementation(async (input: string) => {
    const url = new URL(input, 'http://localhost')
    if (url.pathname === '/api/v1/auth/session') return response({ code: 'UNAUTHENTICATED', message: 'Authentication is required.', fieldErrors: [] }, 401)
    if (url.pathname === '/api/health') return response({ status: 'UP' })
    if (url.pathname === '/api/v1/stops') return response({ items: stops, serverTime: details.serverTime })
    if (url.pathname === '/api/v1/trips') return response({ ...page, page: Number(url.searchParams.get('page')) })
    if (url.pathname.endsWith('/seat-availability')) return response(availability)
    return response(details)
  })
  vi.stubGlobal('fetch', fetcher)
})
afterEach(() => { vi.useRealTimers(); window.history.replaceState(null, '', '/') })
async function waitForStops() {
  const input = screen.getByLabelText<HTMLInputElement>('Điểm xuất phát')
  await waitFor(() => expect(input.disabled).toBe(false))
  fireEvent.focus(input)
  await screen.findByRole('option', { name: /Demo Stop C/ })
  fireEvent.keyDown(input, { key: 'Escape' })
}
async function pickStop(label: string, stopName: string) {
  const input = screen.getByLabelText(label)
  fireEvent.focus(input)
  const option = await screen.findByRole('option', { name: new RegExp(stopName) })
  fireEvent.mouseDown(option)
}
async function search() {
  await waitForStops()
  await pickStop('Điểm xuất phát', stops[0].name)
  await pickStop('Điểm trả', stops[1].name)
  fireEvent.change(screen.getByLabelText('Ngày lên xe'), { target: { value: '2026-11-20' } })
  fireEvent.submit(screen.getByLabelText('Điểm xuất phát').closest('form')!)
}
async function openDetails() {
  await search()
  fireEvent.click(await screen.findByRole('button', { name: /Xem chi tiết/ }))
  await screen.findByRole('heading', { name: 'Các điểm dừng theo thứ tự' })
}
describe('public journey connected to API', () => {
  it.each(['Đà Lạt', 'Da Lat', 'La Gi', 'Lagi'])('filters the real destination by %s and searches by UUID', async query => {
    const name = query === 'Đà Lạt' || query === 'Da Lat' ? 'Đà Lạt - Bến xe Liên tỉnh' : 'La Gi - Bến xe La Gi'
    const base = fetcher.getMockImplementation()!
    fetcher.mockImplementation(async (input: string) => input.endsWith('/api/v1/stops')
      ? response({ items: [{ ...stops[0], name: 'TP.HCM - Bến xe Miền Đông' }, { ...stops[1], name }, stops[2]], serverTime: details.serverTime })
      : base(input))
    render(<App />)
    const destination = screen.getByLabelText<HTMLInputElement>('Điểm trả')
    await waitFor(() => expect(destination.disabled).toBe(false))
    fireEvent.focus(destination)
    fireEvent.change(destination, { target: { value: query } })
    expect(screen.queryByRole('option', { name: stops[2].name })).toBeNull()
    fireEvent.mouseDown(await screen.findByRole('option', { name: (_accessibleName, option) => option?.textContent?.includes(name) ?? false }))
    const origin = screen.getByLabelText('Điểm xuất phát')
    fireEvent.focus(origin)
    fireEvent.mouseDown(await screen.findByRole('option', { name: /TP.HCM - Bến xe Miền Đông/ }))
    fireEvent.change(screen.getByLabelText('Ngày lên xe'), { target: { value: '2026-11-20' } })
    fireEvent.submit(destination.closest('form')!)
    await screen.findByRole('button', { name: /Xem chi tiết/ })
    const request = fetcher.mock.calls.find(([url]) => String(url).includes('/api/v1/trips?'))
    expect(new URL(String(request?.[0]), 'http://localhost').searchParams.get('toStopId')).toBe(stops[1].id)
    fireEvent.click(screen.getByRole('button', { name: /Xem chi tiết/ }))
    fireEvent.click(await screen.findByRole('button', { name: /Xem tình trạng ghế/ }))
    await screen.findByLabelText('Ghế A2: Không khả dụng')
  })

  it.each(['/administrator', '/administration'])('keeps %s on the public journey', async path => {
    window.history.replaceState(null, '', path)
    render(<App />)
    await waitForStops()
    expect(screen.queryByRole('heading', { name: 'Quản lý tuyến và điểm dừng' })).toBeNull()
  })
  it.each(['anonymous', 'PASSENGER', 'STAFF'])('guards A01 for %s', async role => {
    const base = fetcher.getMockImplementation()!
    if (role !== 'anonymous') {
      fetcher.mockImplementation(async (input: string) =>
        input.includes('/api/v1/auth/session')
          ? response({ accountId: 'account', fullName: 'User', role })
          : base(input))
    }
    window.history.replaceState(null, '', '/#admin-vehicles')
    render(<App />)
    await screen.findByText(role === 'anonymous' ? '401' : '403')
    expect(screen.queryByRole('region', { name: 'Quản lý xe' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Quản lý xe' })).toBeNull()
    expect(fetcher.mock.calls.some(c => String(c[0]).includes('/api/v1/admin/vehicle'))).toBe(false)
  })

  it('opens A01 from shared Administrator navigation and loads its catalog', async () => {
    const base = fetcher.getMockImplementation()!
    fetcher.mockImplementation(async (input: string) => {
      if (input.includes('/api/v1/auth/session'))
        return response({ accountId: 'admin', fullName: 'Administrator', role: 'ADMINISTRATOR' })
      if (input.includes('/api/v1/admin/vehicle')) return response([])
      return base(input)
    })
    render(<App />)
    fireEvent.click(await screen.findByRole('button', { name: 'Quản lý xe' }))
    await screen.findByRole('heading', { name: 'Danh sách xe (0)' })
    expect(window.location.hash).toBe('#admin-vehicles')
    expect(fetcher.mock.calls.some(c => String(c[0]).endsWith('/api/v1/admin/vehicles'))).toBe(true)
    expect(fetcher.mock.calls.some(c => String(c[0]).endsWith('/api/v1/admin/vehicle-layout-templates'))).toBe(true)
  })

  it('guards A02 for anonymous users', async () => {
    window.history.replaceState(null, '', '/#admin-routes')
    render(<App />)
    await screen.findByText('401')
    expect(screen.queryByRole('region', { name: 'Route and Stop management' })).toBeNull()
    expect(fetcher.mock.calls.some(c => String(c[0]).includes('/api/v1/admin/routes'))).toBe(false)
  })
  it.each(['PASSENGER', 'STAFF'])('guards A02 for %s', async role => {
    const base = fetcher.getMockImplementation()!
    fetcher.mockImplementation(async (input: string) =>
      input.includes('/api/v1/auth/session')
        ? response({ accountId: 'account', fullName: 'User', role })
        : base(input))
    window.history.replaceState(null, '', '/#admin-routes')
    render(<App />)
    await screen.findByText('403')
    expect(fetcher.mock.calls.some(c => String(c[0]).includes('/api/v1/admin/routes'))).toBe(false)
  })
  it.each(['Cập nhật trạng thái', 'Soát vé chuyến này'])('keeps Staff in S01 and opens %s for the last selected trip', async action => {
    const base = fetcher.getMockImplementation()!
    const departure = {
      tripId: details.tripId,
      tripCode: 'DEMO-002',
      route: { routeId: details.route!.id, routeCode: 'DEMO', routeName: details.route!.name },
      firstStopDepartureTime: details.stops[0].plannedDepartureTime,
      vehicle: { vehicleId: details.vehicle!.id, vehicleCode: 'BUS-01', licensePlate: '47B-123.45' },
      status: details.status,
      confirmedIssuedTicketCount: null,
      checkedInTicketCount: null,
      ticketStatisticsAvailable: false,
    }
    fetcher.mockImplementation(async (input: string) => {
      if (input.includes('/api/v1/auth/session')) {
        return response({ accountId: 'staff', fullName: 'Test Staff', role: 'STAFF' })
      }
      if (input.includes('/api/v1/staff/upcoming-departures')) {
        return response({
          items: [{ ...departure, tripId: '22222222-2222-4222-8222-222222222222', tripCode: 'DEMO-001' }, departure],
          filters: { fromDate: '2026-11-20', toDate: '2026-11-20', routeId: null, status: null },
          serverTime: details.serverTime,
        })
      }
      if (input === `/api/v1/trips/${details.tripId}`) return response({ ...details, selectedSegment: null })
      return base(input)
    })
    render(<App />)
    fireEvent.click(await screen.findByRole('button', { name: 'Chuyến sắp khởi hành' }))
    await screen.findByRole('heading', { name: 'Chuyến sắp khởi hành' })
    expect(window.location.hash).toBe('#staff-departures')
    const [first] = await screen.findAllByRole('button', { name: 'Chọn chuyến' })
    expect(screen.queryByRole('button', { name: 'Cập nhật trạng thái' })).toBeNull()

    fireEvent.click(first)
    expect(await screen.findByText('Đã chọn chuyến')).toBeTruthy()
    expect(window.location.hash).toBe('#staff-departures')
    expect(screen.getAllByRole('article')).toHaveLength(1)
    fireEvent.click(screen.getByRole('button', { name: 'Bỏ chọn chuyến' }))
    const second = (await screen.findAllByRole('button', { name: 'Chọn chuyến' }))[1]
    fireEvent.click(second)
    expect(second.getAttribute('aria-pressed')).toBe('true')

    fireEvent.click(within(screen.getByRole('region', { name: 'Chuyến sắp khởi hành' })).getByRole('button', { name: action }))
    if (action === 'Soát vé chuyến này') {
      expect(window.location.hash).toBe('#staff-checkin')
      expect(await screen.findByText('Đã chọn chuyến')).toBeTruthy()
      expect(screen.getByRole('status').textContent).toContain('DEMO-002')
      return
    }
    expect(window.location.hash).toBe('#staff-trip-status')
    expect(fetcher.mock.calls.some(([url]) => url === `/api/v1/trips/${details.tripId}`)).toBe(true)
    await screen.findByRole('button', { name: 'Khởi hành' })
    expect(screen.getAllByRole('heading', { name: details.route!.name }).length).toBeGreaterThan(0)
  })

  it('lets Staff open Soát vé from the menu for lookup and from S01 on the selected Trip', async () => {
    const base = fetcher.getMockImplementation()!
    const departure = {
      tripId: details.tripId,
      tripCode: 'DEMO-002',
      route: { routeId: details.route!.id, routeCode: 'DEMO', routeName: details.route!.name },
      firstStopDepartureTime: details.stops[0].plannedDepartureTime,
      vehicle: { vehicleId: details.vehicle!.id, vehicleCode: 'BUS-01', licensePlate: '47B-123.45' },
      status: details.status,
      confirmedIssuedTicketCount: null,
      checkedInTicketCount: null,
      ticketStatisticsAvailable: false,
    }
    const secondTripId = '22222222-2222-4222-8222-222222222222'
    fetcher.mockImplementation(async (input: string) => {
      if (input.includes('/api/v1/auth/session')) {
        return response({ accountId: 'staff', fullName: 'Test Staff', role: 'STAFF' })
      }
      if (input.includes('/api/v1/staff/upcoming-departures')) {
        // Echo the requested window like the backend.
        const query = new URL(input, 'http://localhost').searchParams
        return response({
          items: [departure, { ...departure, tripId: secondTripId, tripCode: 'DEMO-001' }],
          filters: { fromDate: query.get('fromDate'), toDate: query.get('toDate'), routeId: null, status: null },
          serverTime: details.serverTime,
        })
      }
      return base(input)
    })
    render(<App />)

    fireEvent.click(await screen.findByRole('button', { name: 'Soát vé' }))
    expect(window.location.hash).toBe('#staff-checkin')
    expect((await screen.findByRole('tab', { name: /Tra cứu Booking/ })).getAttribute('aria-selected')).toBe('true')

    fireEvent.click(screen.getByRole('button', { name: 'Chuyến sắp khởi hành' }))
    const [, second] = await screen.findAllByRole('button', { name: 'Chọn chuyến' })
    expect(screen.queryByRole('button', { name: 'Soát vé chuyến này' })).toBeNull()
    fireEvent.click(second)
    fireEvent.click(await screen.findByRole('button', { name: 'Soát vé chuyến này' }))

    expect(window.location.hash).toBe('#staff-checkin')
    expect((await screen.findByRole('tab', { name: /Soát vé & check-in/ })).getAttribute('aria-selected')).toBe('true')
    const checkIn = () => within(screen.getByRole('tabpanel', { name: /Soát vé & check-in/ }))
    const selected = await checkIn().findByRole('button', { pressed: true })
    expect(selected.closest('article')?.textContent).toContain('DEMO-001')
    expect(fetcher.mock.calls.some(([input]) => String(input).includes('check-in'))).toBe(false)

    fireEvent.click(screen.getByRole('button', { name: 'Soát vé' }))
    expect(window.location.hash).toBe('#staff-checkin')
    expect(screen.getByRole('tab', { name: /Tra cứu Booking/ }).getAttribute('aria-selected')).toBe('true')
    fireEvent.click(screen.getByRole('tab', { name: /Soát vé & check-in/ }))
    expect(await checkIn().findAllByRole('button', { name: 'Chọn chuyến' })).toHaveLength(2)
    expect(checkIn().queryByRole('button', { pressed: true })).toBeNull()
  })

  it.each(['ADMINISTRATOR', 'PASSENGER'])('hides Soát vé from %s and blocks the direct link', async role => {
    const base = fetcher.getMockImplementation()!
    fetcher.mockImplementation(async (input: string) =>
      input.includes('/api/v1/auth/session')
        ? response({ accountId: 'account', fullName: 'User', role })
        : base(input))
    window.history.replaceState(null, '', '/#staff-checkin')
    render(<App />)
    await screen.findByText('403')
    expect(screen.getByRole('heading', { name: 'Không có quyền truy cập' })).toBeTruthy()
    expect(screen.queryByRole('button', { name: 'Soát vé' })).toBeNull()
    expect(screen.queryByRole('tablist', { name: 'Chức năng soát vé' })).toBeNull()
    expect(fetcher.mock.calls.some(([input]) => String(input).includes('/api/v1/staff/'))).toBe(false)
  })

  it('asks an anonymous visitor to sign in before Soát vé and keeps the return route', async () => {
    window.history.replaceState(null, '', '/#staff-checkin')
    render(<App />)
    await screen.findByText('401')
    expect(screen.queryByRole('button', { name: 'Soát vé' })).toBeNull()
    fireEvent.click(screen.getByRole('button', { name: 'Đăng nhập để tiếp tục' }))
    expect(window.location.hash).toBe('#login')
    expect(screen.getByText(/Sau khi đăng nhập, bạn sẽ quay lại màn hình/).textContent).toContain('Soát vé & check-in')
  })

  it('blocks a Passenger from opening S01 directly', async () => {
    const base = fetcher.getMockImplementation()!
    fetcher.mockImplementation(async (input: string) =>
      input.includes('/api/v1/auth/session')
        ? response({ accountId: 'passenger', fullName: 'Test Passenger', role: 'PASSENGER' })
        : base(input))
    window.history.replaceState(null, '', '/#staff-departures')
    render(<App />)
    await screen.findByText('403')
    expect(screen.queryByRole('button', { name: 'Chuyến sắp khởi hành' })).toBeNull()
    expect(fetcher.mock.calls.some(([input]) => String(input).includes('/api/v1/staff/upcoming-departures'))).toBe(false)
  })

  it('blocks an Administrator from opening S01 directly', async () => {
    const base = fetcher.getMockImplementation()!
    fetcher.mockImplementation(async (input: string) =>
      input.includes('/api/v1/auth/session')
        ? response({ accountId: 'admin', fullName: 'Administrator', role: 'ADMINISTRATOR' })
        : base(input))
    window.history.replaceState(null, '', '/#staff-departures')
    render(<App />)
    await screen.findByText('403')
    expect(screen.queryByRole('button', { name: 'Chuyến sắp khởi hành' })).toBeNull()
    expect(fetcher.mock.calls.some(([input]) => String(input).includes('/api/v1/staff/upcoming-departures'))).toBe(false)
  })

  it('blocks anonymous access to S01 and preserves staff-departures returnTo', async () => {
    window.history.replaceState(null, '', '/#staff-departures')
    render(<App />)
    await screen.findByText('401')
    expect(fetcher.mock.calls.some(([input]) => String(input).includes('/api/v1/staff/upcoming-departures'))).toBe(false)
    fireEvent.click(screen.getByRole('button', { name: 'Đăng nhập để tiếp tục' }))
    expect(window.location.hash).toBe('#login')
    expect(screen.getByText(/Sau khi đăng nhập, bạn sẽ quay lại màn hình/).textContent).toContain('Chuyến sắp khởi hành')
  })

  it('syncs shared session to login with returnTo and clears S01 data on mid-session 401', async () => {
    const today = vietnamToday()
    const base = fetcher.getMockImplementation()!
    let authenticated = true
    let departuresCall = 0
    fetcher.mockImplementation(async (input: string) => {
      if (input.includes('/api/v1/auth/session')) {
        return authenticated
          ? response({ accountId: 'staff', fullName: 'Test Staff', role: 'STAFF' })
          : response({ code: 'UNAUTHENTICATED', message: 'Expired', fieldErrors: [] }, 401)
      }
      if (input.includes('/api/v1/staff/upcoming-departures')) {
        departuresCall += 1
        if (departuresCall <= 2) {
          return response({
            items: [{
              tripId: '11111111-1111-4111-8111-111111111111',
              tripCode: null,
              route: { routeId: '44444444-4444-4444-8444-444444444444', routeCode: 'DEMO-ABC', routeName: 'Sài Gòn – Đà Lạt' },
              firstStopDepartureTime: '2026-11-20T02:00:00Z',
              vehicle: { vehicleId: '66666666-6666-4666-8666-666666666666', vehicleCode: 'BUS-01', licensePlate: '47B-123.45' },
              status: 'Scheduled',
              confirmedIssuedTicketCount: null,
              checkedInTicketCount: null,
              ticketStatisticsAvailable: false,
            }],
            filters: { fromDate: today, toDate: today, routeId: null, status: null },
            serverTime: details.serverTime,
          })
        }
        return response({ code: 'UNAUTHENTICATED', message: 'Expired', fieldErrors: [] }, 401)
      }
      return base(input)
    })

    window.history.replaceState(null, '', '/#staff-departures')
    render(<App />)
    await screen.findByText('Sài Gòn – Đà Lạt')
    fireEvent.click(screen.getByRole('button', { name: 'Chọn chuyến' }))
    expect(screen.getByText('Đã chọn chuyến')).toBeTruthy()

    authenticated = false
    fireEvent.click(screen.getByRole('button', { name: 'Làm mới' }))
    await screen.findByText('401')
    expect(screen.queryByText('Sài Gòn – Đà Lạt')).toBeNull()
    expect(screen.queryByText(/Test Staff/)).toBeNull()
    expect(screen.getByText(/Phiên đăng nhập đã hết hạn/)).toBeTruthy()
    fireEvent.click(screen.getByRole('button', { name: 'Đăng nhập để tiếp tục' }))
    expect(window.location.hash).toBe('#login')
    expect(screen.getByText(/Sau khi đăng nhập, bạn sẽ quay lại màn hình/).textContent).toContain('Chuyến sắp khởi hành')
  })

  it('keeps S01 on 403 without remount loop or logout when session is still STAFF', async () => {
    const today = vietnamToday()
    const base = fetcher.getMockImplementation()!
    let departuresCall = 0
    let sessionCalls = 0
    fetcher.mockImplementation(async (input: string) => {
      if (input.includes('/api/v1/auth/session')) {
        sessionCalls += 1
        return response({ accountId: 'staff', fullName: 'Test Staff', role: 'STAFF' })
      }
      if (input.includes('/api/v1/staff/upcoming-departures')) {
        departuresCall += 1
        if (departuresCall <= 2) {
          return response({
            items: [{
              tripId: '11111111-1111-4111-8111-111111111111',
              tripCode: null,
              route: { routeId: '44444444-4444-4444-8444-444444444444', routeCode: 'DEMO-ABC', routeName: 'Sài Gòn – Đà Lạt' },
              firstStopDepartureTime: '2026-11-20T02:00:00Z',
              vehicle: { vehicleId: '66666666-6666-4666-8666-666666666666', vehicleCode: 'BUS-01', licensePlate: '47B-123.45' },
              status: 'Scheduled',
              confirmedIssuedTicketCount: null,
              checkedInTicketCount: null,
              ticketStatisticsAvailable: false,
            }],
            filters: { fromDate: today, toDate: today, routeId: null, status: null },
            serverTime: details.serverTime,
          })
        }
        return response({ code: 'ACCESS_DENIED', message: 'Forbidden', fieldErrors: [] }, 403)
      }
      return base(input)
    })

    window.history.replaceState(null, '', '/#staff-departures')
    render(<App />)
    await screen.findByText('Sài Gòn – Đà Lạt')
    const initialSessionCalls = sessionCalls

    fireEvent.click(screen.getByRole('button', { name: 'Làm mới' }))
    await screen.findByText('Tài khoản không có quyền Staff')
    await waitFor(() => expect(sessionCalls).toBe(initialSessionCalls + 1))
    expect(departuresCall).toBe(4)
    expect(screen.queryByText('Sài Gòn – Đà Lạt')).toBeNull()
    expect(screen.queryByText(/Phiên đăng nhập đã hết hạn/)).toBeNull()
    expect(fetcher.mock.calls.some(([input]) => String(input).includes('/api/v1/auth/logout'))).toBe(false)
  })

  it('does not treat 503 during 403 session sync as session expiry or logout', async () => {
    const today = vietnamToday()
    const base = fetcher.getMockImplementation()!
    let sessionBroken = false
    let departuresCall = 0
    fetcher.mockImplementation(async (input: string) => {
      if (input.includes('/api/v1/auth/session')) {
        return sessionBroken
          ? response({ code: 'UNAVAILABLE', message: 'Session store down', fieldErrors: [] }, 503)
          : response({ accountId: 'staff', fullName: 'Test Staff', role: 'STAFF' })
      }
      if (input.includes('/api/v1/staff/upcoming-departures')) {
        departuresCall += 1
        if (departuresCall <= 2) {
          return response({
            items: [{
              tripId: '11111111-1111-4111-8111-111111111111',
              tripCode: null,
              route: { routeId: '44444444-4444-4444-8444-444444444444', routeCode: 'DEMO-ABC', routeName: 'Sài Gòn – Đà Lạt' },
              firstStopDepartureTime: '2026-11-20T02:00:00Z',
              vehicle: { vehicleId: '66666666-6666-4666-8666-666666666666', vehicleCode: 'BUS-01', licensePlate: '47B-123.45' },
              status: 'Scheduled',
              confirmedIssuedTicketCount: null,
              checkedInTicketCount: null,
              ticketStatisticsAvailable: false,
            }],
            filters: { fromDate: today, toDate: today, routeId: null, status: null },
            serverTime: details.serverTime,
          })
        }
        return response({ code: 'ACCESS_DENIED', message: 'Forbidden', fieldErrors: [] }, 403)
      }
      return base(input)
    })

    window.history.replaceState(null, '', '/#staff-departures')
    render(<App />)
    await screen.findByText('Sài Gòn – Đà Lạt')

    sessionBroken = true
    fireEvent.click(screen.getByRole('button', { name: 'Làm mới' }))
    await screen.findByText('Tài khoản không có quyền Staff')
    expect(screen.queryByText(/Phiên đăng nhập đã hết hạn/)).toBeNull()
    expect(screen.getByText(/Test Staff/)).toBeTruthy()
    expect(fetcher.mock.calls.some(([input]) => String(input).includes('/api/v1/auth/logout'))).toBe(false)
  })

  it('does not force login when user navigates away before a pending S01 request fails', async () => {
    const base = fetcher.getMockImplementation()!
    let resolveDepartures: ((res: ReturnType<typeof response>) => void) | undefined
    fetcher.mockImplementation(async (input: string) => {
      if (input.includes('/api/v1/auth/session')) {
        return response({ accountId: 'staff', fullName: 'Test Staff', role: 'STAFF' })
      }
      if (input.includes('/api/v1/staff/upcoming-departures')) {
        return new Promise<ReturnType<typeof response>>(resolve => { resolveDepartures = resolve })
      }
      return base(input)
    })

    window.history.replaceState(null, '', '/#staff-departures')
    render(<App />)
    await waitFor(() => expect(resolveDepartures).toBeDefined())

    fireEvent.click(screen.getByRole('button', { name: 'Trang chủ' }))
    expect(window.location.hash).toBe('#home')
    resolveDepartures?.(response({ code: 'UNAUTHENTICATED', message: 'Expired', fieldErrors: [] }, 401))
    await waitFor(() => expect(window.location.hash).toBe('#home'))
  })

  it('ignores stale 401 from a previous session after logout and new Staff login', async () => {
    const today = vietnamToday()
    const base = fetcher.getMockImplementation()!
    let currentUser = { accountId: 'staff-1', fullName: 'Staff One', role: 'STAFF' }
    let resolveStale401: ((res: ReturnType<typeof response>) => void) | undefined
    let departuresCall = 0
    fetcher.mockImplementation(async (input: string) => {
      if (input.includes('/api/v1/auth/session')) {
        return response(currentUser)
      }
      if (input.includes('/api/session/csrf')) {
        return response({ headerName: 'X-CSRF-TOKEN', token: 'csrf-token' })
      }
      if (input.includes('/api/v1/auth/logout')) {
        return new Response(null, { status: 204 })
      }
      if (input.includes('/api/v1/auth/login')) {
        currentUser = { accountId: 'staff-2', fullName: 'Staff Two', role: 'STAFF' }
        return response(currentUser)
      }
      if (input.includes('/api/v1/staff/upcoming-departures')) {
        departuresCall += 1
        if (departuresCall === 1) {
          return new Promise<ReturnType<typeof response>>(resolve => { resolveStale401 = resolve })
        }
        return response({
          items: [],
          filters: { fromDate: today, toDate: today, routeId: null, status: null },
          serverTime: details.serverTime,
        })
      }
      return base(input)
    })

    window.history.replaceState(null, '', '/#staff-departures')
    render(<App />)
    await waitFor(() => expect(resolveStale401).toBeDefined())

    fireEvent.click(await screen.findByRole('button', { name: 'Tài khoản' }))
    fireEvent.click(screen.getByRole('button', { name: 'Đăng xuất' }))
    await screen.findByText(/Bạn đã đăng xuất khỏi hệ thống/)

    fireEvent.click(screen.getByRole('button', { name: 'Đăng nhập' }))
    fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'staff2@example.com' } })
    fireEvent.change(screen.getByLabelText('Mật khẩu'), { target: { value: 'secret123' } })
    fireEvent.click(within(screen.getByRole('main')).getByRole('button', { name: 'Đăng nhập' }))
    await screen.findByText(/Staff Two/)

    resolveStale401?.(response({ code: 'UNAUTHENTICATED', message: 'Old session expired', fieldErrors: [] }, 401))
    await waitFor(() => expect(screen.getByText(/Staff Two/)).toBeTruthy())
    expect(screen.queryByText(/Phiên đăng nhập đã hết hạn/)).toBeNull()
  })

  it('syncs shared role on mid-session 403 without logging out or marking session expired', async () => {
    const today = vietnamToday()
    const base = fetcher.getMockImplementation()!
    let role: 'STAFF' | 'PASSENGER' = 'STAFF'
    let departuresCall = 0
    fetcher.mockImplementation(async (input: string) => {
      if (input.includes('/api/v1/auth/session')) {
        return response({ accountId: 'staff', fullName: 'Test Staff', role })
      }
      if (input.includes('/api/v1/staff/upcoming-departures')) {
        departuresCall += 1
        if (departuresCall <= 2) {
          return response({
            items: [{
              tripId: '11111111-1111-4111-8111-111111111111',
              tripCode: null,
              route: { routeId: '44444444-4444-4444-8444-444444444444', routeCode: 'DEMO-ABC', routeName: 'Sài Gòn – Đà Lạt' },
              firstStopDepartureTime: '2026-11-20T02:00:00Z',
              vehicle: { vehicleId: '66666666-6666-4666-8666-666666666666', vehicleCode: 'BUS-01', licensePlate: '47B-123.45' },
              status: 'Scheduled',
              confirmedIssuedTicketCount: null,
              checkedInTicketCount: null,
              ticketStatisticsAvailable: false,
            }],
            filters: { fromDate: today, toDate: today, routeId: null, status: null },
            serverTime: details.serverTime,
          })
        }
        return response({ code: 'ACCESS_DENIED', message: 'Forbidden', fieldErrors: [] }, 403)
      }
      return base(input)
    })

    window.history.replaceState(null, '', '/#staff-departures')
    render(<App />)
    await screen.findByText('Sài Gòn – Đà Lạt')

    role = 'PASSENGER'
    fireEvent.click(screen.getByRole('button', { name: 'Làm mới' }))
    await screen.findByText('403')
    expect(screen.queryByText('Sài Gòn – Đà Lạt')).toBeNull()
    expect(screen.queryByText(/Phiên đăng nhập đã hết hạn/)).toBeNull()
    expect(fetcher.mock.calls.some(([input]) => String(input).includes('/api/v1/auth/logout'))).toBe(false)
  })

  it('opens A02 from shared Administrator navigation', async () => {
    const base = fetcher.getMockImplementation()!
    fetcher.mockImplementation(async (input: string) => {
      if (input.includes('/api/v1/auth/session'))
        return response({ accountId: 'admin', fullName: 'Administrator', role: 'ADMINISTRATOR' })
      if (input.includes('/api/v1/admin/')) return response([])
      return base(input)
    })
    render(<App />)
    fireEvent.click(await screen.findByRole('button', { name: 'Tuy\u1ebfn v\u00e0 tr\u1ea1m' }))
    await screen.findByRole('region', { name: 'Route and Stop management' })
    expect(fetcher.mock.calls.some(c => String(c[0]).includes('/api/v1/admin/routes'))).toBe(true)
    expect(window.location.hash).toBe('#admin-routes')
  })
  it('keeps the existing Administrator dashboard entry', async () => {
    const base = fetcher.getMockImplementation()!
    fetcher.mockImplementation(async (input: string) => {
      if (input.includes('/api/v1/auth/session'))
        return response({ accountId: 'admin', fullName: 'Administrator', role: 'ADMINISTRATOR' })
      if (input.includes('/api/v1/admin/')) return response([])
      return base(input)
    })
    window.history.replaceState(null, '', '/#admin-dashboard')
    render(<App />)
    await screen.findByRole('heading', { name: 'Quản lý lịch và chuyến' })
    expect(window.location.hash).toBe('#admin-dashboard')
    fireEvent.click(screen.getByRole('button', { name: 'Quản lý tuyến và điểm dừng' }))
    await screen.findByRole('region', { name: 'Route and Stop management' })
    expect(window.location.hash).toBe('#admin-routes')
    expect(screen.getByRole('button', { name: 'Tuyến và trạm' }).classList.contains('nav-active')).toBe(true)
    expect(screen.getByRole('button', { name: 'Quản trị' }).classList.contains('nav-active')).toBe(false)
  })
  it.each(['login', 'register'])('keeps the %s route available anonymously', async route => {
    window.history.replaceState(null, '', `/#${route}`)
    render(<App />)
    await screen.findByLabelText('Email')
    expect(window.location.hash).toBe(`#${route}`)
  })
  it('loads three Stops and hides Schedule and prototype controls', async () => {
    render(<App />)
    await waitForStops()
    expect(screen.queryByRole('button', { name: 'Lịch trình' })).toBeNull()
    expect(screen.queryByText(/Preview nhánh/)).toBeNull()
  })
  it('preserves Trip and Segment through details, seats and back', async () => {
    render(<App />); await openDetails()
    fireEvent.click(screen.getByRole('button', { name: /Xem tình trạng ghế/ }))
    await screen.findByLabelText('Ghế A1: Còn trống')
    expect(screen.getByLabelText('Ghế A2: Không khả dụng')).toBeTruthy()
    expect(fetcher.mock.calls.map(c => c[0]).some(url => String(url).includes(`${trip.tripId}/seat-availability?fromStopId=${stops[0].id}&toStopId=${stops[1].id}`))).toBe(true)
    fireEvent.click(screen.getByRole('button', { name: /Quay lại/ }))
    await screen.findByRole('button', { name: /Xem tình trạng ghế/ })
  })
  it('rejects identical Stops before calling search API', async () => {
    render(<App />)
    await waitForStops()
    await pickStop('Điểm xuất phát', stops[0].name)
    await pickStop('Điểm trả', stops[0].name)
    fireEvent.submit(screen.getByLabelText('Điểm xuất phát').closest('form')!)
    expect(screen.getByRole('alert').textContent).toContain('khác nhau')
    expect(fetcher.mock.calls.some(c => String(c[0]).includes('/trips?'))).toBe(false)
  })
  it('shows empty results from the server', async () => {
    fetcher.mockImplementation(async (input: string) => input.includes('/trips?')
      ? response({ ...page, items: [], totalElements: 0, totalPages: 0 }) : response({ items: stops, serverTime: details.serverTime }))
    render(<App />); await search()
    await screen.findByRole('heading', { name: 'Không có chuyến phù hợp' })
  })
  it('renders actual HTTP search failure and retries', async () => {
    const base = fetcher.getMockImplementation()!
    let failed = false
    fetcher.mockImplementation(async (input: string) => {
      if (input.includes('/trips?') && !failed) { failed = true; return response({ code: 'TRIP_DATA_UNAVAILABLE', message: 'Không thể xác minh chuyến xe', fieldErrors: [] }, 503) }
      return base(input)
    })
    render(<App />); await search()
    await screen.findByRole('alert')
    fireEvent.click(screen.getByRole('button', { name: 'Thử lại' }))
    await screen.findByRole('button', { name: /Xem chi tiết/ })
  })
  it('B01: shows a Vietnamese criteria error by code, not the server text, and returns to the form', async () => {
    const base = fetcher.getMockImplementation()!
    fetcher.mockImplementation(async (input: string) => input.includes('/trips?')
      ? response({ code: 'INVALID_SEGMENT', message: 'Boarding Stop must precede alighting Stop.', fieldErrors: [{ field: 'toStopId', message: 'Boarding Stop must precede alighting Stop.' }] }, 422)
      : base(input))
    render(<App />); await search()
    const alert = await screen.findByRole('alert')
    expect(within(alert).getByRole('heading', { name: 'Đoạn đường chưa hợp lệ' })).toBeTruthy()
    expect(alert.textContent).not.toContain('Boarding Stop')
    expect(within(alert).queryByRole('button', { name: 'Thử lại' })).toBeNull()
    fireEvent.click(within(alert).getByRole('button', { name: 'Sửa tiêu chí tìm kiếm' }))
    expect(screen.getByLabelText<HTMLInputElement>('Điểm xuất phát').value).toBe(stops[0].name)
    expect(screen.getByLabelText<HTMLInputElement>('Điểm trả').value).toBe(stops[1].name)
  })
  it('B01: names invalid fields once in Vietnamese', async () => {
    const base = fetcher.getMockImplementation()!
    fetcher.mockImplementation(async (input: string) => input.includes('/trips?')
      ? response({ code: 'INVALID_REQUEST', message: 'Request parameters are invalid.', fieldErrors: [{ field: 'boardingDate', message: 'Supply one valid value.' }, { field: 'boardingDate', message: 'Supply one valid value.' }] }, 400)
      : base(input))
    render(<App />); await search()
    const alert = await screen.findByRole('alert')
    expect(within(alert).getByText('Hãy kiểm tra lại ngày lên xe.')).toBeTruthy()
    expect(alert.textContent).not.toMatch(/Request parameters|Supply one/)
  })
  it('B01: a missing Trip offers the way back to search', async () => {
    const base = fetcher.getMockImplementation()!
    fetcher.mockImplementation(async (input: string) => input.includes(`/trips/${trip.tripId}`)
      ? response({ code: 'TRIP_NOT_FOUND', message: 'Không tìm thấy chuyến xe', fieldErrors: [] }, 404) : base(input))
    render(<App />); await search()
    fireEvent.click(await screen.findByRole('button', { name: /Xem chi tiết/ }))
    const alert = await screen.findByRole('alert')
    expect(within(alert).getByRole('heading', { name: 'Chuyến không còn khả dụng' })).toBeTruthy()
    fireEvent.click(within(alert).getByRole('button', { name: 'Về trang tìm chuyến' }))
    expect(screen.getByLabelText('Điểm xuất phát')).toBeTruthy()
  })
  it('B02: a 409 on seats hides the seat map and offers details or another trip', async () => {
    const base = fetcher.getMockImplementation()!
    fetcher.mockImplementation(async (input: string) => input.includes('/seat-availability')
      ? response({ code: 'TRIP_NOT_BOOKABLE', message: 'Chuyến xe đã đóng bán', fieldErrors: [] }, 409) : base(input))
    render(<App />); await openDetails()
    fireEvent.click(screen.getByRole('button', { name: /Xem tình trạng ghế/ }))
    const alert = await screen.findByRole('alert')
    expect(within(alert).getByRole('heading', { name: 'Chuyến không còn mở bán' })).toBeTruthy()
    expect(screen.queryByLabelText(/^Ghế /)).toBeNull()
    expect(screen.queryByText(/Đang xác minh lại/)).toBeNull()
    expect(within(alert).queryByRole('button', { name: 'Thử lại' })).toBeNull()
    expect(within(alert).getByRole('button', { name: 'Về chi tiết chuyến' })).toBeTruthy()
    fireEvent.click(within(alert).getByRole('button', { name: 'Chọn chuyến khác' }))
    await screen.findByRole('button', { name: /Xem chi tiết/ })
  })
  it('B03: all seats unavailable suggests another trip or segment', async () => {
    const base = fetcher.getMockImplementation()!
    const full = { ...availability, seats: availability.seats.map(s => ({ ...s, status: 'UNAVAILABLE' as const, expiresAt: null })) }
    fetcher.mockImplementation(async (input: string) => input.includes('/seat-availability') ? response(full) : base(input))
    render(<App />); await openDetails()
    fireEvent.click(screen.getByRole('button', { name: /Xem tình trạng ghế/ }))
    await screen.findByRole('heading', { name: 'Đoạn này đã hết ghế trống' })
    expect(screen.queryByLabelText(/: Còn trống$/)).toBeNull()
    expect(screen.getByRole('button', { name: 'Chọn chuyến khác' })).toBeTruthy()
    fireEvent.click(screen.getByRole('button', { name: 'Đổi điểm đón, điểm trả' }))
    expect(screen.getByLabelText<HTMLInputElement>('Điểm xuất phát').value).toBe(stops[0].name)
  })
  it('keeps the retryable seat state for a transient 503', async () => {
    const base = fetcher.getMockImplementation()!
    fetcher.mockImplementation(async (input: string) => input.includes('/seat-availability')
      ? response({ code: 'AVAILABILITY_UNAVAILABLE', message: 'Không thể xác minh', fieldErrors: [] }, 503) : base(input))
    render(<App />); await openDetails()
    fireEvent.click(screen.getByRole('button', { name: /Xem tình trạng ghế/ }))
    const alert = await screen.findByRole('alert')
    expect(within(alert).getByText('Chưa xác minh được tình trạng ghế. Hãy thử lại sau ít phút.')).toBeTruthy()
    expect(within(alert).getByRole('button', { name: 'Thử lại' })).toBeTruthy()
  })
  it('preserves metadata and renders a second search page', async () => {
    const base = fetcher.getMockImplementation()!
    fetcher.mockImplementation(async (input: string) => input.includes('/trips?')
      ? response({ ...page, page: Number(new URL(input, 'http://localhost').searchParams.get('page')), totalElements: 21, totalPages: 2 }) : base(input))
    render(<App />); await search()
    fireEvent.click(await screen.findByRole('button', { name: 'Trang sau' }))
    await waitFor(() => expect(screen.getByText(/Trang 2\/2/)).toBeTruthy())
    expect(fetcher.mock.calls.some(c => String(c[0]).includes('page=1'))).toBe(true)
  })
  it.each(['TRIP_NOT_SCHEDULED', 'BOOKING_CLOSED', 'ESSENTIAL_DATA_INCOMPLETE'])('blocks continuation for %s and preserves facts', async reason => {
    const base = fetcher.getMockImplementation()!
    fetcher.mockImplementation(async (input: string) => input.includes(`/trips/${trip.tripId}`)
      ? response({ ...details, bookingEligibility: { allowed: false, reasons: [reason] } }) : base(input))
    render(<App />); await openDetails()
    expect(screen.getByRole<HTMLButtonElement>('button', { name: /Xem tình trạng ghế/ }).disabled).toBe(true)
    expect(screen.getAllByText(/100\.000/).length).toBeGreaterThan(0)
  })
  it('renders nullable partial details without crashing', async () => {
    const base = fetcher.getMockImplementation()!
    fetcher.mockImplementation(async (input: string) => input.includes(`/trips/${trip.tripId}`)
      ? response({ ...details, route: null, vehicle: null, selectedSegment: null, stops: [], legFares: [], bookingEligibility: { allowed: false, reasons: ['ESSENTIAL_DATA_INCOMPLETE'] } }) : base(input))
    render(<App />); await openDetails()
    expect(screen.getByText('Chưa có giá')).toBeTruthy()
  })
  it('shows loading and ignores late responses after navigating away', async () => {
    const base = fetcher.getMockImplementation()!
    let resolve: ((value: ReturnType<typeof response>) => void) | undefined
    fetcher.mockImplementation((input: string) => input.includes('/trips?') ? new Promise(r => { resolve = r }) : base(input))
    render(<App />); await search()
    await screen.findByText('Đang tìm chuyến')
    fireEvent.click(screen.getByRole('button', { name: /Quay lại/ }))
    await act(async () => resolve?.(response(page)))
    expect(screen.queryByRole('button', { name: /Xem chi tiết/ })).toBeNull()
    expect(within(screen.getByLabelText('Điểm xuất phát').closest('form')!).getByRole('button', { name: /Tìm chuyến/ })).toBeTruthy()
  })
  it('omits header quick search, supports typing in stop fields, and traps focus in the guide modal', async () => {
    render(<App />)
    await waitForStops()
    expect(screen.queryByRole('searchbox', { name: 'Tìm điểm đón' })).toBeNull()
    expect(screen.queryByText('Hành khách · Xem công khai')).toBeNull()

    const fromInput = screen.getByLabelText<HTMLInputElement>('Điểm xuất phát')
    fireEvent.focus(fromInput)
    fireEvent.change(fromInput, { target: { value: 'Stop B' } })
    expect(screen.getByRole('option', { name: /Demo Stop B/ })).toBeTruthy()
    expect(screen.queryByRole('option', { name: /Demo Stop A/ })).toBeNull()
    fireEvent.keyDown(fromInput, { key: 'Enter' })
    expect(fromInput.value).toBe('Demo Stop B')

    const trigger = screen.getByRole('button', { name: /Hướng dẫn tra cứu$/ })
    trigger.focus()
    fireEvent.click(trigger)

    const dialog = screen.getByRole('dialog', { name: 'Hướng dẫn tìm chuyến' })
    expect(document.activeElement).toBe(dialog)

    const closeBtn = within(dialog).getByRole('button', { name: 'Đóng hộp thoại' })
    const confirmBtn = within(dialog).getByRole('button', { name: 'Đã hiểu' })

    fireEvent.keyDown(window, { key: 'Tab', shiftKey: true })
    expect(document.activeElement).toBe(confirmBtn)

    fireEvent.keyDown(window, { key: 'Tab' })
    expect(document.activeElement).toBe(closeBtn)

    fireEvent.keyDown(window, { key: 'Escape' })
    expect(screen.queryByRole('dialog')).toBeNull()
    expect(document.activeElement).toBe(trigger)

    const scrollIntoView = vi.fn()
    const workSection = document.getElementById('work')!
    workSection.scrollIntoView = scrollIntoView
    fireEvent.click(screen.getByRole('button', { name: /cung đường biển Đà Nẵng - Huế/i }))
    expect(scrollIntoView).toHaveBeenCalledWith({ behavior: 'smooth', block: 'start' })
    expect(screen.getByRole('heading', { name: 'Cung Đường Biển Đà Nẵng – Huế' })).toBeTruthy()
  })
})
