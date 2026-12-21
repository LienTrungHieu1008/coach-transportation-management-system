import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { csrfManager } from '../../../shared/api/httpClient'
import { SessionContext, type SessionContextValue } from '../../../shared/session/sessionContext'
import type { UserRole } from '../../../shared/session/sessionTypes'
import { StaffCheckInPage } from './StaffCheckInPage'

const tripId = '21000000-0000-4000-8000-000000000501'
const otherTripId = '21000000-0000-4000-8000-000000000502'
const firstStop = '21000000-0000-4000-8000-000000000101'
const lastStop = '21000000-0000-4000-8000-000000000104'
const staffId = '31000000-0000-4000-8000-000000000001'

const booking = (overrides: Record<string, unknown> = {}) => ({
  bookingId: '41000000-0000-4000-8000-000000000001', bookingReference: 'BK-AAA111', bookingStatus: 'Confirmed',
  paymentStatus: 'Succeeded', contactName: 'Nguyễn Văn A', contactPhone: '0901234567', tripId,
  boardingStopId: firstStop, boardingStopName: 'Bến xe Miền Đông', alightingStopId: lastStop, alightingStopName: 'Bến xe Đà Lạt',
  plannedBoardingTime: '2026-11-20T00:15:00Z',
  tickets: [
    { ticketCode: 'TK-AAA1', travellerName: 'Nguyễn Văn A', seatCode: 'A01', ticketStatus: 'Valid' },
    { ticketCode: 'TK-AAA2', travellerName: 'Trần Thị B', seatCode: 'A02', ticketStatus: 'CheckedIn' },
  ],
  ...overrides,
})
const eligibility = (overrides: Record<string, unknown> = {}) => ({
  eligible: true, ticketCode: 'TK-AAA1', ticketStatus: 'Valid', bookingReference: 'BK-AAA111', bookingStatus: 'Confirmed',
  tripId, tripStatus: 'Scheduled', travellerName: 'Nguyễn Văn A', seatCode: 'A01', boardingStopId: firstStop,
  boardingStopName: 'Bến xe Miền Đông', alightingStopId: lastStop, alightingStopName: 'Bến xe Đà Lạt',
  plannedBoardingTime: '2026-11-20T00:15:00Z', ...overrides,
})
const json = (value: unknown, status = 200) =>
  new Response(JSON.stringify(value), { status, headers: { 'Content-Type': 'application/json' } })
const problem = (status: number, code: string, message = 'Lỗi', extra: Record<string, unknown> = {}) =>
  json({ code, message, fieldErrors: [], ...extra }, status)

type Handler = (url: URL, init: RequestInit) => Response | Promise<Response>
let routes: [RegExp, Handler][] = []
const fetcher = vi.fn(async (input: RequestInfo | URL, init: RequestInit = {}) => {
  const url = new URL(String(input), 'http://localhost')
  if (url.pathname === '/api/session/csrf') return json({ token: 'test-token', headerName: 'X-CSRF-TOKEN' })
  if (url.pathname === '/api/v1/staff/upcoming-departures') return json({
    items: [tripId, otherTripId].map((id, index) => ({ tripId: id, tripCode: `PICK-${index + 1}`,
      route: { routeId: firstStop, routeCode: 'HN-DL', routeName: 'Hà Nội – Đà Lạt' },
      firstStopDepartureTime: `2026-11-20T0${index + 1}:00:00Z`,
      vehicle: { vehicleId: lastStop, vehicleCode: 'BUS', licensePlate: `29B-000.0${index + 1}` },
      status: 'Scheduled', ticketStatisticsAvailable: true, confirmedIssuedTicketCount: 1, checkedInTicketCount: 0 })),
    filters: { fromDate: url.searchParams.get('fromDate'), toDate: url.searchParams.get('toDate'), routeId: null, status: null },
    serverTime: '2026-11-20T00:00:00Z',
  })
  const route = routes.find(([pattern]) => pattern.test(`${init.method ?? 'GET'} ${url.pathname}`))
  if (!route) throw new Error(`Unexpected ${init.method ?? 'GET'} ${url.pathname}`)
  return route[1](url, init)
})
const calls = (pattern: RegExp) => fetcher.mock.calls.filter(([input, init]) =>
  pattern.test(`${init?.method ?? 'GET'} ${new URL(String(input), 'http://localhost').pathname}`))

function session(roles: UserRole[] = ['STAFF']): SessionContextValue {
  return {
    status: 'authenticated', user: null, restoreError: null, notice: null, clearNotice: vi.fn(), setNotice: vi.fn(),
    refreshSession: vi.fn(), syncSession: vi.fn(), login: vi.fn(), logout: vi.fn(),
    hasRole: (...wanted: UserRole[]) => wanted.some(role => roles.includes(role)),
  }
}
function renderPage(props: Parameters<typeof StaffCheckInPage>[0] = {}, roles?: UserRole[]) {
  return render(<SessionContext.Provider value={session(roles)}><StaffCheckInPage {...props} /></SessionContext.Provider>)
}
function lookup(kind: string, value: string) {
  const panel = lookupPanel()
  fireEvent.click(panel.getByRole('radio', { name: kind }))
  fireEvent.change(panel.getByLabelText(kind === 'SĐT liên hệ' ? 'Nhập SĐT liên hệ' : `Nhập ${kind.toLowerCase()}`), { target: { value } })
  fireEvent.click(panel.getByRole('button', { name: 'Tra cứu' }))
}
const checkInPanel = () => within(document.getElementById('staff-ci-panel-checkin') as HTMLElement)
const lookupPanel = () => within(document.getElementById('staff-ci-panel-lookup') as HTMLElement)

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date('2026-11-20T00:00:00Z'))
  csrfManager.clearToken()
  routes = []
  fetcher.mockClear()
  vi.stubGlobal('fetch', fetcher)
})
afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
})

describe('S02 — Staff booking/ticket lookup', () => {
  it('looks up by booking reference and shows the selected record read-only, without payment-provider data', async () => {
    routes = [[/^GET \/api\/v1\/staff\/booking-lookup$/, () => json({ items: [booking()], truncated: false })]]
    renderPage()
    lookup('Mã đặt chỗ', ' bk-aaa111 ')
    expect((await screen.findByRole('button', { name: /BK-AAA111/ })).getAttribute('aria-pressed')).toBe('true')

    const url = new URL(String(calls(/booking-lookup/)[0][0]), 'http://localhost')
    expect(url.searchParams.get('bookingReference')).toBe('bk-aaa111')
    expect(url.search.split('&')).toHaveLength(1)
    const detail = within(screen.getByRole('region', { name: /Booking BK-AAA111/ }))
    expect(detail.getByText('0901234567')).toBeTruthy()
    expect(detail.getByText('07:15 20/11/2026')).toBeTruthy()
    expect(detail.getAllByText('Đã xác nhận')).toHaveLength(1)
    expect(detail.getByText('Đã thanh toán')).toBeTruthy()
    expect(detail.getByText('Hợp lệ')).toBeTruthy()
    expect(detail.getByText('Đã check-in')).toBeTruthy()
    expect(detail.getByText('A02')).toBeTruthy()
    expect(document.body.textContent).not.toMatch(/vnp_|email/i)
    expect(calls(/^POST/)).toHaveLength(0)
  })

  it('normalises a phone with spaces and dashes and never auto-selects one of several matches', async () => {
    routes = [[/booking-lookup$/, () => json({ items: [
      booking(),
      booking({ bookingId: '41000000-0000-4000-8000-000000000002', bookingReference: 'BK-BBB222', contactName: 'Lê Văn C',
        plannedBoardingTime: '2026-11-20T02:00:00Z', tickets: [] }),
    ], truncated: true })]]
    renderPage()
    lookup('SĐT liên hệ', '0901 234-567')

    expect(await screen.findByText('2 Booking')).toBeTruthy()
    const url = new URL(String(calls(/booking-lookup/)[0][0]), 'http://localhost')
    expect(url.searchParams.get('contactPhone')).toBe('0901234567')
    expect(screen.getByText(/Có nhiều Booking khớp/)).toBeTruthy()
    expect(screen.getByText(/Có hơn 2 Booking khớp/)).toBeTruthy()
    expect(screen.queryByRole('region', { name: /Booking BK-/ })).toBeNull()
    fireEvent.click(screen.getByRole('button', { name: /BK-BBB222/ }))
    expect(screen.getByRole('region', { name: /Booking BK-BBB222/ })).toBeTruthy()
    expect(screen.getByText(/Booking chưa có vé/)).toBeTruthy()
  })

  it('rejects invalid input on the client and shows server validation and empty results', async () => {
    routes = [[/booking-lookup$/, url => url.searchParams.get('ticketCode') === 'TK-NONE'
      ? json({ items: [], truncated: false })
      : json({ code: 'INVALID_REQUEST', message: 'Sai', fieldErrors: [{ field: 'ticketCode', message: 'Mã vé không hợp lệ.' }] }, 400)]]
    renderPage()
    lookup('SĐT liên hệ', '12ab')
    expect((await screen.findByRole('alert')).textContent).toContain('8–15 chữ số')
    expect(lookupPanel().getByLabelText('Nhập SĐT liên hệ').getAttribute('aria-invalid')).toBe('true')
    expect(calls(/booking-lookup/)).toHaveLength(0)

    lookup('Mã vé', 'TK-NONE')
    expect(await screen.findByText('Không tìm thấy Booking phù hợp')).toBeTruthy()
    lookup('Mã vé', 'TK-BAD')
    expect((await screen.findByRole('alert')).textContent).toContain('Mã vé không hợp lệ.')
  })

  it.each([[401, 'UNAUTHENTICATED', 'Phiên Staff đã hết hạn'], [403, 'ACCESS_DENIED', 'Tài khoản không có quyền Staff']] as const)(
    'clears data and reports HTTP %i', async (status, code, title) => {
      const onAccessLost = vi.fn()
      routes = [[/booking-lookup$/, () => problem(status, code)]]
      renderPage({ onAccessLost })
      lookup('Mã vé', 'TK-AAA1')
      expect((await screen.findByRole('alert')).textContent).toContain(title)
      expect(onAccessLost).toHaveBeenCalledWith(status)
      expect(screen.queryByText('Kết quả')).toBeNull()
    })
})

describe('S03/C01 — Staff check-in', () => {
  it('hands a ticket over from lookup, validates it, then records check-in only after confirmation', async () => {
    routes = [
      [/booking-lookup$/, () => json({ items: [booking()], truncated: false })],
      [/^GET .*\/tickets\/TK-AAA1\/check-in-eligibility$/, () => json(eligibility())],
      [/^POST .*\/check-ins$/, () => json({ ticketCode: 'TK-AAA1', ticketStatus: 'CheckedIn', bookingReference: 'BK-AAA111',
        tripId, checkedInAt: '2026-11-20T00:16:05Z', checkedInByStaffId: staffId })],
    ]
    renderPage()
    lookup('Mã đặt chỗ', 'BK-AAA111')
    await screen.findByRole('region', { name: /Booking BK-AAA111/ })
    expect(screen.queryByRole('button', { name: 'Soát vé TK-AAA2 để check-in' })).toBeNull()
    fireEvent.click(screen.getByRole('button', { name: 'Soát vé TK-AAA1 để check-in' }))

    const panel = checkInPanel()
    expect(await panel.findByRole('heading', { name: 'Nguyễn Văn A' })).toBeTruthy()
    expect(screen.getByRole('tab', { name: /Soát vé & check-in/ }).getAttribute('aria-selected')).toBe('true')
    expect(panel.getByText('A01')).toBeTruthy()
    expect(calls(/^POST/)).toHaveLength(0)

    fireEvent.click(panel.getByRole('button', { name: 'Xác nhận check-in' }))
    expect((await panel.findByRole('heading', { name: 'Đã check-in' }))).toBeTruthy()
    expect(panel.getByText('07:16:05')).toBeTruthy()
    const [path, request] = calls(/^POST .*\/check-ins$/)[0]
    expect(path).toBe(`/api/v1/staff/trips/${tripId}/check-ins`)
    expect(new Headers(request?.headers).get('X-CSRF-TOKEN')).toBe('test-token')
    expect(JSON.parse(String(request?.body))).toEqual({ ticketCode: 'TK-AAA1', reviewedBoardingStopId: firstStop })
  })

  it('shows the existing check-in time for an already checked-in ticket and does not offer confirmation', async () => {
    routes = [[/check-in-eligibility$/, () => problem(409, 'ALREADY_CHECKED_IN', 'Đã check-in', { checkedInAt: '2026-11-20T00:15:00Z' })]]
    renderPage({ initialTripId: tripId })
    const panel = checkInPanel()
    fireEvent.change(panel.getByLabelText('Nhập mã vé'), { target: { value: 'tk-aaa2' } })
    fireEvent.click(panel.getByRole('button', { name: 'Kiểm tra vé' }))
    expect((await panel.findByRole('alert')).textContent).toContain('đã check-in lúc 07:15 20/11/2026')
    expect(calls(/check-in-eligibility/)[0][0]).toBe(`/api/v1/staff/trips/${tripId}/tickets/TK-AAA2/check-in-eligibility`)
    expect(panel.queryByRole('button', { name: 'Xác nhận check-in' })).toBeNull()
  })

  it.each([
    [404, 'TICKET_NOT_FOUND', 'Không tìm thấy vé'],
    [422, 'WRONG_TRIP', 'Vé không thuộc chuyến đã chọn'],
    [409, 'TICKET_NOT_VALID', 'Vé đã bị hủy'],
    [409, 'BOOKING_NOT_CONFIRMED', 'Booking chưa được xác nhận'],
    [409, 'TRIP_NOT_ACTIVE', 'Chuyến không còn hoạt động'],
    [409, 'FIRST_STOP_AFTER_DEPARTURE', 'Chuyến đã rời điểm đầu'],
  ] as const)('maps eligibility HTTP %i %s to a specific message', async (status, code, title) => {
    routes = [[/check-in-eligibility$/, () => problem(status, code)]]
    renderPage({ initialTripId: tripId })
    const panel = checkInPanel()
    fireEvent.change(panel.getByLabelText('Nhập mã vé'), { target: { value: 'TK-X' } })
    fireEvent.click(panel.getByRole('button', { name: 'Kiểm tra vé' }))
    expect((await panel.findByRole('alert')).textContent).toContain(title)
  })

  it('lets Staff decline confirmation without any write', async () => {
    routes = [[/check-in-eligibility$/, () => json(eligibility())]]
    renderPage({ initialTripId: tripId })
    const panel = checkInPanel()
    fireEvent.change(panel.getByLabelText('Nhập mã vé'), { target: { value: 'TK-AAA1' } })
    fireEvent.click(panel.getByRole('button', { name: 'Kiểm tra vé' }))
    fireEvent.click(await panel.findByRole('button', { name: 'Không xác nhận' }))
    expect(within(panel.getByLabelText('Kết quả soát vé')).getByRole('status').textContent).toContain('Vé giữ nguyên trạng thái')
    expect(calls(/^POST/)).toHaveLength(0)
  })

  it('lists a booking’s tickets for the trip (A7) and validates only the chosen one', async () => {
    routes = [
      [/^GET .*\/bookings\/BK-AAA111\/tickets$/, () => json({ bookingReference: 'BK-AAA111', tripId, tickets: booking().tickets })],
      [/check-in-eligibility$/, () => json(eligibility({ ticketCode: 'TK-AAA1' }))],
    ]
    renderPage({ initialTripId: tripId })
    const panel = checkInPanel()
    fireEvent.click(panel.getByRole('radio', { name: /Mã đặt chỗ/ }))
    fireEvent.change(panel.getByLabelText('Nhập mã đặt chỗ'), { target: { value: 'bk-aaa111' } })
    fireEvent.click(panel.getByRole('button', { name: 'Xem vé của Booking' }))
    fireEvent.click(await panel.findByRole('button', { name: 'Kiểm tra vé TK-AAA1' }))
    expect(await panel.findByRole('heading', { name: 'Nguyễn Văn A' })).toBeTruthy()
    expect(panel.getByLabelText<HTMLInputElement>('Nhập mã đặt chỗ').value).toBe('bk-aaa111')
    expect(calls(/check-in-eligibility/)).toHaveLength(1)
    expect(calls(/^POST/)).toHaveLength(0)
  })

  it.each([
    ['503 CHECK_IN_UNAVAILABLE', () => problem(503, 'CHECK_IN_UNAVAILABLE'), 'Vé chưa được check-in'],
    ['422 BOARDING_STOP_MISMATCH', () => problem(422, 'BOARDING_STOP_MISMATCH'), 'Điểm lên đã thay đổi'],
    ['409 ALREADY_CHECKED_IN', () => problem(409, 'ALREADY_CHECKED_IN', 'x', { checkedInAt: '2026-11-20T00:15:30Z' }), 'đã check-in lúc 07:15'],
    ['a lost response', () => { throw new TypeError('network') }, 'Không rõ check-in đã được lưu hay chưa'],
  ] as const)('reports a save failure from %s without claiming success', async (_name, answer, text) => {
    routes = [[/check-in-eligibility$/, () => json(eligibility())], [/^POST .*\/check-ins$/, answer]]
    renderPage({ initialTripId: tripId })
    const panel = checkInPanel()
    fireEvent.change(panel.getByLabelText('Nhập mã vé'), { target: { value: 'TK-AAA1' } })
    fireEvent.click(panel.getByRole('button', { name: 'Kiểm tra vé' }))
    fireEvent.click(await panel.findByRole('button', { name: 'Xác nhận check-in' }))
    expect((await panel.findByRole('alert')).textContent).toContain(text)
    expect(panel.queryByText('Đã check-in')).toBeNull()
  })

  it('rejects a response for another trip instead of showing it', async () => {
    routes = [[/check-in-eligibility$/, () => json(eligibility({ tripId: otherTripId }))]]
    renderPage({ initialTripId: tripId })
    const panel = checkInPanel()
    fireEvent.change(panel.getByLabelText('Nhập mã vé'), { target: { value: 'TK-AAA1' } })
    fireEvent.click(panel.getByRole('button', { name: 'Kiểm tra vé' }))
    expect((await panel.findByRole('alert')).textContent).toContain('Chưa thể kiểm tra vé')
    expect(panel.queryByRole('button', { name: 'Xác nhận check-in' })).toBeNull()
  })

  it('asks Staff to choose a trip and validates the ticket code before calling C01', async () => {
    renderPage()
    fireEvent.click(screen.getByRole('tab', { name: /Soát vé & check-in/ }))
    const panel = checkInPanel()
    expect(panel.getByText('Chọn chuyến trước khi kiểm tra vé')).toBeTruthy()
    expect(panel.getByText('Hành khách đưa').textContent).toContain('1')
    fireEvent.click(panel.getByRole('button', { name: 'Kiểm tra vé' }))
    await waitFor(() => expect(panel.getAllByRole('alert')).toHaveLength(2))
    expect(panel.getByText('Chọn chuyến trước khi kiểm tra vé').getAttribute('role')).toBe('alert')
    expect(panel.queryByText(/UUID/i)).toBeNull()
    fireEvent.change(panel.getByLabelText('Nhập mã vé'), { target: { value: 'TK-AAA1' } })
    fireEvent.click(panel.getByRole('button', { name: 'Kiểm tra vé' }))
    expect(panel.getByRole('alert').textContent).toBe('Chọn chuyến trước khi kiểm tra vé')
    expect(calls(/staff\/trips/)).toHaveLength(0)
  })
})

it('clears ticket and ignores pending eligibility after choosing another trip', async () => {
  let release: (value: Response) => void = () => undefined
  routes = [[/check-in-eligibility$/, () => new Promise<Response>(resolve => { release = resolve })]]
  renderPage()
  fireEvent.click(screen.getByRole('tab', { name: /Soát vé & check-in/ }))
  const panel = checkInPanel()
  // Selecting collapses the list to one Trip, so switching Trips goes through "Bỏ chọn chuyến".
  const pick = async (index: number) => {
    if (panel.queryByRole('button', { name: 'Bỏ chọn chuyến' })) fireEvent.click(panel.getByRole('button', { name: 'Bỏ chọn chuyến' }))
    fireEvent.click((await panel.findAllByRole('button', { name: 'Chọn chuyến' }))[index])
  }
  await pick(0)
  fireEvent.change(panel.getByLabelText('Nhập mã vé'), { target: { value: 'TK-AAA1' } })
  fireEvent.click(panel.getByRole('button', { name: 'Kiểm tra vé' }))
  await waitFor(() => expect(calls(/check-in-eligibility/)).toHaveLength(1))
  await pick(1)
  expect(panel.getByLabelText<HTMLInputElement>('Nhập mã vé').value).toBe('')
  await act(async () => release(json(eligibility())))
  expect(panel.queryByRole('button', { name: 'Xác nhận check-in' })).toBeNull()
  expect(panel.getByText('Chờ mã vé')).toBeTruthy()
  routes = [[/check-in-eligibility$/, () => json(eligibility({ tripId: otherTripId }))]]
  fireEvent.change(panel.getByLabelText('Nhập mã vé'), { target: { value: 'TK-AAA1' } })
  fireEvent.click(panel.getByRole('button', { name: 'Kiểm tra vé' }))
  await panel.findByRole('button', { name: 'Xác nhận check-in' })
  expect(calls(/check-in-eligibility/).at(-1)?.[0]).toContain(otherTripId)
  await pick(0)
  expect(panel.queryByRole('button', { name: 'Xác nhận check-in' })).toBeNull()
  expect(panel.getByLabelText<HTMLInputElement>('Nhập mã vé').value).toBe('')
})
