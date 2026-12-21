import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { csrfManager } from '../../shared/api/httpClient'
import { details } from '../../test/journeyFixtures'
import type { UpcomingItem } from './upcomingDepartures/upcomingDeparturesApi'
import { StaffTripStatusPage } from './StaffTripStatusPage'

const departure: UpcomingItem = {
  tripId: details.tripId, tripCode: 'DEMO-002', route: { routeId: details.route!.id, routeCode: 'DEMO', routeName: details.route!.name },
  vehicle: { vehicleId: details.vehicle!.id, vehicleCode: 'BUS-01', licensePlate: '29B-123.45' },
  firstStopDepartureTime: details.stops[0].plannedDepartureTime!, status: 'Scheduled',
  ticketStatisticsAvailable: true, confirmedIssuedTicketCount: 1, checkedInTicketCount: 0,
}
const otherDeparture: UpcomingItem = { ...departure, tripId: '22222222-2222-4222-8222-222222222222', tripCode: 'DEMO-003' }

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date(departure.firstStopDepartureTime))
})
afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
})

function mockPicker(fetcher: (input: string, init: RequestInit) => Promise<Response>, items = () => [departure, otherDeparture]) {
  vi.stubGlobal('fetch', (input: string, init: RequestInit) => {
    if (input.includes('upcoming-departures')) {
      const params = new URL(input, 'http://localhost').searchParams
      const status = params.get('status')
      return Promise.resolve(Response.json({ items: items().filter(item => !status || status === item.status), filters: { fromDate: params.get('fromDate'), toDate: params.get('toDate'), routeId: params.get('routeId'), status }, serverTime: details.serverTime }))
    }
    return fetcher(input, init)
  })
}

it.each([200, 409])('handles HTTP %i when staff starts a trip', async status => {
  csrfManager.clearToken()
  const fetcher = vi.fn()
    .mockResolvedValueOnce(Response.json({ ...details, selectedSegment: null }))
    .mockResolvedValueOnce(Response.json({ token: 'test-token', headerName: 'X-CSRF-TOKEN' }))
    .mockResolvedValueOnce(status === 200
      ? Response.json({ tripId: details.tripId, status: 'Departed' })
      : Response.json({ code: 'STATUS_CHANGED', message: 'Changed', fieldErrors: [] }, { status }))
  mockPicker(fetcher)

  render(<StaffTripStatusPage />)
  fireEvent.click((await screen.findAllByRole('button', { name: 'Chọn chuyến' }))[0])
  fireEvent.click(await screen.findByRole('button', { name: 'Khởi hành' }))

  if (status === 200) {
    expect(await within(await screen.findByRole('article', { name: details.route!.name })).findByText('Đã khởi hành')).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Hoàn thành' })).toBeTruthy()
  } else {
    expect((await screen.findByRole('alert')).textContent).toContain('Chọn lại chuyến để tải lại')
    expect(screen.queryByRole('button', { name: 'Khởi hành' })).toBeNull()
  }
  const [path, request] = fetcher.mock.calls[2]
  expect(path).toBe(`/api/v1/staff/trips/${details.tripId}/status`)
  expect(request.method).toBe('PATCH')
  expect(new Headers(request.headers).get('X-CSRF-TOKEN')).toBe('test-token')
  expect(JSON.parse(request.body)).toEqual({ reviewedStatus: 'Scheduled', nextStatus: 'Departed' })
})

it.each(['change-trip', 'clear-empty', 'change-filter', 'unavailable'] as const)('refreshes a successful status update under the Scheduled filter: %s', async action => {
  csrfManager.clearToken()
  let updated = false
  const fetcher = vi.fn(async (input: string, init: RequestInit) => {
    if (input === '/api/session/csrf') return Response.json({ token: 'test-token', headerName: 'X-CSRF-TOKEN' })
    if (init.method === 'PATCH') {
      updated = true
      return Response.json({ tripId: departure.tripId, status: 'Departed' })
    }
    const tripId = input.endsWith(otherDeparture.tripId) ? otherDeparture.tripId : departure.tripId
    return Response.json({ ...details, tripId, selectedSegment: null })
  })
  mockPicker(fetcher, () => updated
    ? action === 'unavailable' ? [otherDeparture]
      : [{ ...departure, status: 'Departed' }, ...(action === 'clear-empty' ? [] : [otherDeparture])]
    : [departure, otherDeparture])

  render(<StaffTripStatusPage />)
  await screen.findByText('DEMO-002')
  fireEvent.change(screen.getByLabelText('Trạng thái chuyến'), { target: { value: 'Scheduled' } })
  fireEvent.click(screen.getByRole('button', { name: 'Áp dụng bộ lọc' }))
  const [first] = await screen.findAllByRole('button', { name: 'Chọn chuyến' })
  fireEvent.click(first)
  fireEvent.click(await screen.findByRole('button', { name: 'Khởi hành' }))

  const picker = within(screen.getByRole('region', { name: 'Chọn chuyến' }))
  await waitFor(() => expect(picker.getAllByRole('article')).toHaveLength(1))
  if (action === 'unavailable') {
    // The Trip is gone even without the status filter, so the selection clears and the filtered list returns.
    await waitFor(() => expect(picker.getAllByRole('article')[0].textContent).toContain(otherDeparture.tripCode))
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Hoàn thành' })).toBeNull())
    expect(screen.queryByText('Đã cập nhật trạng thái chuyến.')).toBeNull()
  } else {
    await picker.findByText('Chuyến đang thao tác đã chuyển sang trạng thái ngoài bộ lọc.')
    expect(picker.getByText('1 chuyến đang chọn ngoài bộ lọc')).toBeTruthy()
    // The list stays collapsed on the Trip being worked on, even though it left the status filter.
    expect(picker.getAllByRole('article')[0].textContent).toContain(departure.tripCode)
    expect(screen.getByText('Đã cập nhật trạng thái chuyến.')).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Hoàn thành' })).toBeTruthy()
    if (action === 'change-trip') {
      fireEvent.click(picker.getByRole('button', { name: 'Bỏ chọn chuyến' }))
      expect(picker.getAllByRole('article')).toHaveLength(1)
      expect(picker.getAllByRole('article')[0].textContent).toContain(otherDeparture.tripCode)
      const nextTrip = picker.getByRole('button', { name: 'Chọn chuyến' })
      expect(document.activeElement).toBe(nextTrip)
      fireEvent.click(nextTrip)
      expect(await screen.findByRole('button', { name: 'Khởi hành' })).toBeTruthy()
      expect(fetcher.mock.calls.some(([input]) => input === `/api/v1/trips/${otherDeparture.tripId}`)).toBe(true)
    } else if (action === 'clear-empty') {
      fireEvent.click(picker.getByRole('button', { name: 'Bỏ chọn chuyến' }))
      expect(picker.getByText('Không có chuyến phù hợp')).toBeTruthy()
      expect(document.activeElement).toBe(picker.getByRole('button', { name: 'Áp dụng bộ lọc' }))
    } else {
      fireEvent.change(picker.getByLabelText('Trạng thái chuyến'), { target: { value: 'Cancelled' } })
      fireEvent.click(picker.getByRole('button', { name: 'Áp dụng bộ lọc' }))
      await picker.findByText('Không có chuyến phù hợp')
    }
    expect(screen.queryByText('Đã cập nhật trạng thái chuyến.')).toBeNull()
    expect(screen.queryByRole('button', { name: 'Hoàn thành' })).toBeNull()
  }
  expect(fetcher.mock.calls.filter(([, init]) => init.method === 'PATCH')).toHaveLength(1)
})

it('requires a reason and reuses the cancellation operation ID on retry', async () => {
  csrfManager.clearToken()
  const fetcher = vi.fn()
    .mockResolvedValueOnce(Response.json({ ...details, selectedSegment: null }))
    .mockResolvedValueOnce(Response.json({ token: 'test-token', headerName: 'X-CSRF-TOKEN' }))
    .mockRejectedValueOnce(new Error('Connection interrupted'))
    .mockResolvedValueOnce(Response.json({ tripId: details.tripId, status: 'Cancelled' }))
  mockPicker(fetcher)

  render(<StaffTripStatusPage />)
  fireEvent.click((await screen.findAllByRole('button', { name: 'Chọn chuyến' }))[0])
  fireEvent.click(await screen.findByText('Hủy chuyến', { selector: 'summary' }))
  const cancel = await screen.findByRole<HTMLButtonElement>('button', { name: 'Xác nhận hủy chuyến' })
  expect(cancel.disabled).toBe(true)
  fireEvent.change(screen.getByLabelText('Lý do hủy chuyến'), { target: { value: '  Xe không thể vận hành  ' } })
  fireEvent.click(cancel)
  await screen.findByRole('alert')
  fireEvent.click(cancel)

  expect(await screen.findByText('Đã hủy')).toBeTruthy()
  const firstRequest = JSON.parse(fetcher.mock.calls[2][1].body)
  expect(firstRequest).toEqual({
    reviewedStatus: 'Scheduled',
    nextStatus: 'Cancelled',
    cancellationReason: 'Xe không thể vận hành',
    operationId: expect.stringMatching(/^[0-9a-f-]{36}$/),
  })
  expect(JSON.parse(fetcher.mock.calls[3][1].body)).toEqual(firstRequest)
})

it('selects a trip from the list, shows only that trip and requests its UUID', async () => {
  const fetcher = vi.fn().mockResolvedValueOnce(Response.json({ ...details, selectedSegment: null }))
  mockPicker(fetcher)
  render(<StaffTripStatusPage />)
  await screen.findByText('DEMO-002')
  expect(screen.queryByLabelText('Tìm chuyến')).toBeNull()
  const row = screen.getAllByRole('article').find(article => article.textContent?.includes('DEMO-002'))!
  fireEvent.click(within(row).getByRole('button', { name: 'Chọn chuyến' }))
  await screen.findByRole('button', { name: 'Khởi hành' })
  const picker = within(screen.getByRole('region', { name: 'Chọn chuyến' }))
  expect(picker.getAllByRole('article')).toHaveLength(1)
  expect(picker.getByRole('article').textContent).toContain('DEMO-002')
  expect(fetcher.mock.calls[0][0]).toBe(`/api/v1/trips/${details.tripId}`)
})

it('closes cancellation and clears reason on changing trips', async () => {
  const nextId = '22222222-2222-4222-8222-222222222222'
  const fetcher = vi.fn().mockResolvedValueOnce(Response.json({ ...details, selectedSegment: null }))
    .mockResolvedValueOnce(Response.json({ ...details, tripId: nextId, selectedSegment: null }))
  mockPicker(fetcher)
  render(<StaffTripStatusPage />)
  const [a, b] = await screen.findAllByRole('button', { name: 'Chọn chuyến' })
  fireEvent.click(a)
  fireEvent.click(await screen.findByText('Hủy chuyến', { selector: 'summary' }))
  fireEvent.change(screen.getByLabelText('Lý do hủy chuyến'), { target: { value: 'Lý do của A' } })
  expect(b.isConnected).toBe(false)
  fireEvent.click(screen.getByRole('button', { name: 'Bỏ chọn chuyến' }))
  fireEvent.click((await screen.findAllByRole('button', { name: 'Chọn chuyến' }))[1])
  const summary = await screen.findByText('Hủy chuyến', { selector: 'summary' })
  expect(summary.parentElement?.hasAttribute('open')).toBe(false)
  expect(screen.getByLabelText<HTMLInputElement>('Lý do hủy chuyến').value).toBe('')
  expect(fetcher.mock.calls[1][0]).toBe(`/api/v1/trips/${nextId}`)
})
