import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { AdminScheduleTripPage } from './AdminScheduleTripPage'

const scheduleId = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'
const routeId = 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb'
const vehicleId = 'cccccccc-cccc-4ccc-8ccc-cccccccccccc'
const first = 'dddddddd-dddd-4ddd-8ddd-dddddddddddd'
const last = 'eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee'

afterEach(() => vi.unstubAllGlobals())

it('previews without confirming and sends an explicit confirmation', async () => {
  const calls: { path: string; method: string; body?: unknown }[] = []
  vi.stubGlobal('fetch', vi.fn(async (input: string, init?: RequestInit) => {
    const path = new URL(input, 'http://localhost').pathname
    const method = init?.method ?? 'GET'
    calls.push({ path, method, body: init?.body ? JSON.parse(init.body as string) : undefined })
    const body = path === '/api/session/csrf'
      ? { headerName: 'X-CSRF-TOKEN', token: 'test-token' }
      : path === '/api/v1/admin/routes'
        ? [{ id: routeId, code: 'R1', name: 'Route', active: true,
          stops: [{ id: first, name: 'First', order: 0 }, { id: last, name: 'Last', order: 1 }] }]
        : path === '/api/v1/admin/vehicles'
          ? [{ vehicleId, vehicleCode: 'V1', isActive: true }]
          : path === '/api/v1/admin/schedules'
            ? [{ scheduleId, routeId, startDate: '2026-12-21', endDate: '2026-12-21',
              operatingDays: ['MONDAY'], firstDepartureTime: '08:00', retired: false }]
            : path === '/api/v1/admin/trips' ? []
              : path.endsWith('/preview') ? { departureDates: ['2026-12-21'], scheduleId, vehicleId,
                sampleStops: [{ stopId: first, arrival: null, departure: '2026-12-21T01:00:00Z' },
                  { stopId: last, arrival: '2026-12-21T02:00:00Z', departure: null }],
                fares: [{ fromStopId: first, toStopId: last, amountVnd: 0 }] } : []
    return new Response(JSON.stringify(body), { status: method === 'POST' && !path.endsWith('/preview') ? 201 : 200,
      headers: { 'Content-Type': 'application/json' } })
  }))
  render(<AdminScheduleTripPage />)
  await screen.findByRole('heading', { name: 'Lịch khởi hành' })
  await waitFor(() => expect(screen.getByRole('option', { name: scheduleId })).toBeTruthy())
  fireEvent.change(screen.getByLabelText('Lịch'), { target: { value: scheduleId } })
  fireEvent.change(screen.getByLabelText('Xe'), { target: { value: vehicleId } })
  expect(screen.getByRole('button', { name: 'Xem trước' }).hasAttribute('disabled')).toBe(true)
  fireEvent.change(screen.getAllByLabelText('Đến')[1], { target: { value: '60' } })
  fireEvent.change(screen.getByLabelText('Giá chặng tới (VND)'), { target: { value: '0' } })
  fireEvent.click(screen.getByRole('button', { name: 'Xem trước' }))
  await screen.findByText(/Xem trước 1 chuyến/)
  const details = screen.getByLabelText('Chi tiết xem trước')
  expect(details.textContent).toContain('Xe: V1')
  expect(details.textContent).toContain('First: đến —, đi')
  expect(details.textContent).toContain('Last: đến')
  expect(details.textContent).toContain('08:00')
  expect(details.textContent).toContain('09:00')
  expect(details.textContent).toContain('First → Last: 0 VND')
  expect(calls.filter(call => call.path === '/api/v1/admin/trip-generations')).toHaveLength(0)
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận tạo' }))
  await waitFor(() => expect(calls.filter(call => call.path === '/api/v1/admin/trip-generations')).toHaveLength(1))
  expect(calls.find(call => call.path === '/api/v1/admin/trip-generations')?.body)
    .toEqual(calls.find(call => call.path.endsWith('/preview'))?.body)
})

it('requires explicit stop times and fare, and ignores a stale preview response', async () => {
  let resolvePreview!: (response: Response) => void
  const requests: { path: string; body?: GenerationInputForTest }[] = []
  vi.stubGlobal('fetch', vi.fn(async (input: string, init?: RequestInit) => {
    const path = new URL(input, 'http://localhost').pathname
    requests.push({ path, body: init?.body ? JSON.parse(init.body as string) : undefined })
    if (path.endsWith('/preview')) return new Promise<Response>(resolve => { resolvePreview = resolve })
    const body = path === '/api/session/csrf' ? { headerName: 'X-CSRF-TOKEN', token: 'test-token' }
      : path === '/api/v1/admin/routes' ? [{ id: routeId, code: 'R1', name: 'Route', active: true,
        stops: [{ id: first, name: 'First', order: 0 }, { id: last, name: 'Last', order: 1 }] }]
        : path === '/api/v1/admin/vehicles' ? [{ vehicleId, vehicleCode: 'V1', isActive: true }]
          : path === '/api/v1/admin/schedules' ? [{ scheduleId, routeId, startDate: '2026-12-21',
            endDate: '2026-12-21', operatingDays: ['MONDAY'], firstDepartureTime: '08:00', retired: false }]
            : []
    return new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } })
  }))
  render(<AdminScheduleTripPage />)
  await screen.findByRole('heading', { name: 'Lịch khởi hành' })
  const scheduleButton = await screen.findByRole('button', { name: /R1 · 08:00/ })
  fireEvent.click(scheduleButton)
  expect(screen.getAllByLabelText('Đến')).toHaveLength(2)
  fireEvent.change(screen.getByLabelText('Xe'), { target: { value: vehicleId } })
  expect(screen.getByRole('button', { name: 'Xem trước' }).hasAttribute('disabled')).toBe(true)
  fireEvent.change(screen.getAllByLabelText('Đến')[1], { target: { value: '60' } })
  expect(screen.getByRole('button', { name: 'Xem trước' }).hasAttribute('disabled')).toBe(true)
  fireEvent.change(screen.getByLabelText('Giá chặng tới (VND)'), { target: { value: '0' } })
  expect(screen.getByRole('button', { name: 'Xem trước' }).hasAttribute('disabled')).toBe(false)
  fireEvent.click(screen.getByRole('button', { name: 'Xem trước' }))
  await waitFor(() => expect(requests.filter(request => request.path.endsWith('/preview'))).toHaveLength(1))
  const saveSchedule = screen.getByRole('button', { name: 'Lưu lịch' })
  expect(saveSchedule.hasAttribute('disabled')).toBe(true)
  fireEvent.change(screen.getByLabelText('Giá chặng tới (VND)'), { target: { value: '' } })
  expect(screen.getByRole('button', { name: 'Xem trước' }).hasAttribute('disabled')).toBe(true)
  await act(async () => {
    resolvePreview(new Response(JSON.stringify({ departureDates: ['2026-12-21'], scheduleId, vehicleId,
      sampleStops: [], fares: [] }), { headers: { 'Content-Type': 'application/json' } }))
  })
  await waitFor(() => expect(saveSchedule.hasAttribute('disabled')).toBe(false))
  expect(screen.queryByText(/Xem trước 1 chuyến/)).toBeNull()
  expect(screen.getByRole('button', { name: 'Xác nhận tạo' }).hasAttribute('disabled')).toBe(true)
  expect(requests.filter(request => request.path === '/api/v1/admin/trip-generations')).toHaveLength(0)
  expect(requests.find(request => request.path.endsWith('/preview'))?.body?.fares[0].amountVnd).toBe(0)
})

type GenerationInputForTest = { fares: { amountVnd: number | null }[] }

it('keeps Trip editing separate and clears configuration when its Route changes', async () => {
  const otherRoute = '11111111-1111-4111-8111-111111111111'
  const otherFirst = '22222222-2222-4222-8222-222222222222'
  const otherLast = '33333333-3333-4333-8333-333333333333'
  vi.stubGlobal('fetch', vi.fn(async (input: string) => {
    const path = new URL(input, 'http://localhost').pathname
    const body = path === '/api/v1/admin/routes' ? [
      { id: routeId, code: 'R1', name: 'Original', active: true,
        stops: [{ id: first, name: 'First', order: 0 }, { id: last, name: 'Last', order: 1 }] },
      { id: otherRoute, code: 'R2', name: 'Replacement', active: true,
        stops: [{ id: otherFirst, name: 'New first', order: 0 },
          { id: otherLast, name: 'New last', order: 1 }] },
    ] : path === '/api/v1/admin/vehicles' ? [{ vehicleId, vehicleCode: 'V1', isActive: true }]
      : path === '/api/v1/admin/schedules' ? [{ scheduleId, routeId, startDate: '2026-12-21',
        endDate: '2026-12-21', operatingDays: ['MONDAY'], firstDepartureTime: '08:00', retired: false }]
        : path === '/api/v1/admin/trips' ? [{ tripId: '99999999-9999-4999-8999-999999999999',
          tripCode: 'TRP-0000000001', scheduleId, routeId, vehicleId, departureDate: '2026-12-21',
          status: 'Scheduled', stops: [{ stopId: first, arrival: null, departure: '2026-12-21T01:00:00Z' },
            { stopId: last, arrival: '2026-12-21T02:00:00Z', departure: null }],
          fares: [{ fromStopId: first, toStopId: last, amountVnd: 100 }] }] : []
    return new Response(JSON.stringify(body), { headers: { 'Content-Type': 'application/json' } })
  }))
  render(<AdminScheduleTripPage />)
  fireEvent.click(await screen.findByRole('button', { name: /TRP-0000000001/ }))
  expect(screen.queryByRole('button', { name: 'Xác nhận tạo' })).toBeNull()
  expect(screen.queryByRole('button', { name: 'Xem trước' })).toBeNull()
  expect(screen.getByRole('button', { name: 'Lưu sửa chuyến' }).hasAttribute('disabled')).toBe(false)
  fireEvent.change(screen.getByLabelText('Tuyến khi sửa chuyến'), { target: { value: otherRoute } })
  expect(screen.getByText('New first')).toBeTruthy()
  expect(screen.getByText('New last')).toBeTruthy()
  expect((screen.getAllByLabelText('Đến')[1] as HTMLInputElement).value).toBe('')
  expect((screen.getByLabelText('Giá chặng tới (VND)') as HTMLInputElement).value).toBe('')
  expect(screen.getByRole('button', { name: 'Lưu sửa chuyến' }).hasAttribute('disabled')).toBe(true)
})
