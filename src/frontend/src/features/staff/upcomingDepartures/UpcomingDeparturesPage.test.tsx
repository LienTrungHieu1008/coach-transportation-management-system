import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { UpcomingDeparturesPage } from './UpcomingDeparturesPage'

const routeId = '44444444-4444-4444-8444-444444444444'
const firstId = '11111111-1111-4111-8111-111111111111'
const secondId = '11111111-1111-4111-8111-111111111112'
const otherRouteId = '44444444-4444-4444-8444-444444444445'
const base = {
  tripId: firstId, tripCode: null, route: { routeId, routeCode: 'DEMO-ABC', routeName: 'Sài Gòn – Đà Lạt' },
  firstStopDepartureTime: '2026-11-20T02:00:00Z',
  vehicle: { vehicleId: '66666666-6666-4666-8666-666666666666', vehicleCode: 'BUS-01', licensePlate: '47B-123.45' },
  status: 'Scheduled', confirmedIssuedTicketCount: null, checkedInTicketCount: null, ticketStatisticsAvailable: false,
}
function payload(items: unknown[] = [base]) {
  return { items, filters: { fromDate: '2026-11-20', toDate: '2026-11-20', routeId: null, status: null }, serverTime: '2026-11-19T17:00:00Z' }
}
const json = (value: unknown, status = 200) => new Response(JSON.stringify(value), { status, headers: { 'Content-Type': 'application/json' } })
const fetcher = vi.fn()
const requested = (url: string) => {
  const query = new URL(url, 'http://localhost').searchParams
  return { fromDate: query.get('fromDate'), toDate: query.get('toDate'), routeId: query.get('routeId'), status: query.get('status') }
}
beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date('2026-11-19T17:00:00Z'))
  fetcher.mockReset().mockImplementation((url: string) => Promise.resolve(json({ ...payload(), filters: requested(url) })))
  vi.stubGlobal('fetch', fetcher)
})
afterEach(() => vi.useRealTimers())

describe('Staff upcoming departures page', () => {
  it('loads Vietnam today and shows real Trip fields, null versus verified zero, and actual tripId selection', async () => {
    const onSelectTrip = vi.fn()
    fetcher.mockImplementation((url: string) => Promise.resolve(json({ ...payload([base, { ...base, tripId: secondId, tripCode: 'REAL-002',
      firstStopDepartureTime: '2026-11-20T03:00:00Z', ticketStatisticsAvailable: true,
      confirmedIssuedTicketCount: 0, checkedInTicketCount: 0 }]), filters: requested(url) })))
    render(<UpcomingDeparturesPage onSelectTrip={onSelectTrip} />)
    expect(screen.getByLabelText<HTMLInputElement>('Từ ngày').value).toBe('2026-11-20')
    expect(screen.getByLabelText<HTMLInputElement>('Đến ngày').value).toBe('2026-11-20')
    await screen.findAllByText('Sài Gòn – Đà Lạt')
    expect(fetcher.mock.calls[0][0]).toContain('/api/v1/staff/upcoming-departures?fromDate=2026-11-20&toDate=2026-11-20')
    expect(screen.getAllByText('47B-123.45')).toHaveLength(2)
    expect(screen.getByText('Chưa có mã chuyến')).toBeTruthy()
    expect(screen.getAllByText('Chưa có dữ liệu vé')).toHaveLength(2)
    const rows = screen.getAllByRole('article')
    expect(within(rows[1]).getAllByText('0')).toHaveLength(2)
    fireEvent.click(within(rows[1]).getByRole('button', { name: 'Chọn chuyến' }))
    expect(onSelectTrip).toHaveBeenCalledWith(secondId)
    expect(screen.getByRole('status').textContent).toContain('REAL-002 · Sài Gòn – Đà Lạt · 10:00')
    // The panel only shows the label and actions; Trip details stay in the listed row and are read out for screen readers.
    expect(within(screen.getByRole('status')).getByText(/REAL-002/).classList.contains('sr-only')).toBe(true)
    // Selecting collapses the list to the chosen Trip only.
    let listed = screen.getAllByRole('article')
    expect(listed).toHaveLength(1)
    expect(within(listed[0]).getByText('REAL-002')).toBeTruthy()
    expect(within(listed[0]).getByRole('button', { name: '✓ Đã chọn' }).getAttribute('aria-pressed')).toBe('true')
    expect(listed[0].getAttribute('data-selected')).toBe('true')
    expect(screen.getByText('Hiển thị 1/2 chuyến')).toBeTruthy()
    // Clearing shows the whole filtered list again, then another Trip can be chosen.
    fireEvent.click(screen.getByRole('button', { name: 'Bỏ chọn chuyến' }))
    expect(screen.queryByText('Đã chọn chuyến')).toBeNull()
    listed = screen.getAllByRole('article')
    expect(listed).toHaveLength(2)
    expect(listed.map(row => row.getAttribute('data-selected'))).toEqual(['false', 'false'])
    expect(screen.getByText('2 chuyến')).toBeTruthy()
    // Keyboard focus returns to the Trip that was just cleared instead of falling back to the page.
    expect(document.activeElement).toBe(within(listed[1]).getByRole('button', { name: 'Chọn chuyến' }))
    fireEvent.click(within(listed[0]).getByRole('button', { name: 'Chọn chuyến' }))
    expect(onSelectTrip).toHaveBeenLastCalledWith(firstId)
    expect(screen.getByRole('status').textContent).toContain('Chưa có mã chuyến · Sài Gòn – Đà Lạt · 09:00')
    expect(screen.getAllByRole('article')).toHaveLength(1)
    // Pressing the selected row's button also clears the selection.
    fireEvent.click(screen.getByRole('button', { name: '✓ Đã chọn' }))
    expect(screen.getAllByRole('article')).toHaveLength(2)
    expect(document.activeElement).toBe(within(screen.getAllByRole('article')[0]).getByRole('button', { name: 'Chọn chuyến' }))
    fireEvent.click(within(screen.getAllByRole('article')[0]).getByRole('button', { name: 'Chọn chuyến' }))
    fireEvent.change(screen.getByLabelText('Trạng thái chuyến'), { target: { value: 'Scheduled' } })
    fireEvent.click(screen.getByRole('button', { name: 'Áp dụng bộ lọc' }))
    await screen.findAllByRole('article')
    expect(screen.getByText('Đã chọn chuyến')).toBeTruthy()
    expect(screen.getAllByRole('article')).toHaveLength(1)
    expect(screen.getAllByRole('article')[0].getAttribute('data-selected')).toBe('true')
  })

  it('has no free-text trip search box', async () => {
    render(<UpcomingDeparturesPage />)
    await screen.findByText('Sài Gòn – Đà Lạt')
    expect(screen.queryByLabelText('Tìm chuyến')).toBeNull()
    expect(screen.queryByPlaceholderText('Mã chuyến, tên/mã tuyến hoặc biển số')).toBeNull()
  })

  it('validates seven inclusive dates and requests a selected route UUID with status', async () => {
    render(<UpcomingDeparturesPage />)
    await screen.findByText('Sài Gòn – Đà Lạt')
    fireEvent.change(screen.getByLabelText('Đến ngày'), { target: { value: '2026-11-27' } })
    fireEvent.click(screen.getByRole('button', { name: 'Áp dụng bộ lọc' }))
    expect(screen.getByRole('alert').textContent).toContain('tối đa 7 ngày')
    expect(fetcher).toHaveBeenCalledTimes(2)
    fireEvent.change(screen.getByLabelText('Đến ngày'), { target: { value: '2026-11-26' } })
    await screen.findByRole('option', { name: 'DEMO-ABC · Sài Gòn – Đà Lạt' })
    expect(requested(String(fetcher.mock.calls.at(-1)?.[0]))).toEqual({
      fromDate: '2026-11-20', toDate: '2026-11-26', routeId: null, status: null,
    })
    fireEvent.change(screen.getByLabelText('Chọn tuyến'), { target: { value: routeId } })
    fireEvent.change(screen.getByLabelText('Trạng thái chuyến'), { target: { value: 'Cancelled' } })
    fetcher.mockResolvedValueOnce(json({ ...payload([]), filters: { fromDate: '2026-11-20', toDate: '2026-11-26', routeId, status: 'Cancelled' } }))
    fireEvent.click(screen.getByRole('button', { name: 'Áp dụng bộ lọc' }))
    await screen.findByText('Không có chuyến phù hợp')
    const url = String(fetcher.mock.calls.at(-1)?.[0])
    expect(url).toContain('routeId=44444444-4444-4444-8444-444444444444')
    expect(url).toContain('status=Cancelled')
  })

  it('clears the S01 selection when a newly applied status filter excludes the trip', async () => {
    fetcher.mockImplementation((url: string) => {
      const filters = requested(url)
      const items = !filters.status || filters.status === base.status ? [base] : []
      return Promise.resolve(json({ ...payload(items), filters }))
    })
    render(<UpcomingDeparturesPage onOpenCheckIn={vi.fn()} onOpenTripStatus={vi.fn()} />)
    fireEvent.click(await screen.findByRole('button', { name: 'Chọn chuyến' }))
    expect(screen.getByText('Đã chọn chuyến')).toBeTruthy()
    fireEvent.change(screen.getByLabelText('Trạng thái chuyến'), { target: { value: 'Departed' } })
    fireEvent.click(screen.getByRole('button', { name: 'Áp dụng bộ lọc' }))
    await screen.findByText('Không có chuyến phù hợp')
    expect(screen.queryByText('Đã chọn chuyến')).toBeNull()
    expect(screen.queryByRole('button', { name: 'Soát vé chuyến này' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Cập nhật trạng thái' })).toBeNull()
  })

  it('searches by name and code, switches routes after filtering, and clears the old UUID on edit', async () => {
    const other = { ...base, tripId: secondId, route: { routeId: otherRouteId, routeCode: 'DEMO-XYZ', routeName: 'Hà Nội – Huế' } }
    fetcher.mockImplementation((url: string) => {
      const filters = requested(url)
      const items = [base, other].filter(item => !filters.routeId || item.route.routeId === filters.routeId)
      return Promise.resolve(json({ ...payload(items), filters }))
    })
    render(<UpcomingDeparturesPage />)
    await screen.findByRole('option', { name: 'DEMO-ABC · Sài Gòn – Đà Lạt' })
    const search = screen.getByLabelText('Tìm tuyến')
    const picker = screen.getByLabelText('Chọn tuyến')
    const apply = screen.getByRole('button', { name: 'Áp dụng bộ lọc' })
    fireEvent.change(search, { target: { value: 'da lat' } })
    expect(screen.queryByRole('option', { name: /DEMO-XYZ/ })).toBeNull()
    fireEvent.change(picker, { target: { value: routeId } })
    fireEvent.click(apply)
    await waitFor(() => expect(screen.getAllByRole('article')).toHaveLength(1))
    expect(requested(String(fetcher.mock.calls.at(-1)?.[0])).routeId).toBe(routeId)
    fireEvent.change(search, { target: { value: 'xyz' } })
    expect(screen.getByRole('option', { name: 'DEMO-XYZ · Hà Nội – Huế' })).toBeTruthy()
    fireEvent.click(apply)
    expect(screen.getByRole('alert').textContent).toContain('Hãy chọn một tuyến')
    expect(requested(String(fetcher.mock.calls.at(-1)?.[0])).routeId).toBe(routeId)
    fireEvent.change(picker, { target: { value: otherRouteId } })
    fireEvent.click(apply)
    await screen.findByRole('heading', { name: 'Hà Nội – Huế' })
    expect(requested(String(fetcher.mock.calls.at(-1)?.[0])).routeId).toBe(otherRouteId)
    fireEvent.change(search, { target: { value: 'abc' } })
    fireEvent.change(search, { target: { value: '' } })
    fireEvent.click(apply)
    await waitFor(() => expect(screen.getAllByRole('article')).toHaveLength(2))
    expect(requested(String(fetcher.mock.calls.at(-1)?.[0])).routeId).toBeNull()
    fireEvent.change(picker, { target: { value: routeId } })
    fireEvent.change(picker, { target: { value: '' } })
    fireEvent.click(apply)
    await waitFor(() => expect(screen.getAllByRole('article')).toHaveLength(2))
    expect(requested(String(fetcher.mock.calls.at(-1)?.[0])).routeId).toBeNull()
  })

  it('shows loading, empty, error and retry states without inventing departures', async () => {
    let resolveFirst: ((response: Response) => void) | undefined
    fetcher.mockResolvedValueOnce(json(payload()))
      .mockImplementationOnce(() => new Promise<Response>(resolve => { resolveFirst = resolve }))
      .mockResolvedValueOnce(json(payload()))
      .mockResolvedValueOnce(json({ code: 'TRIP_DATA_UNAVAILABLE', message: 'failed', fieldErrors: [] }, 503))
      .mockResolvedValueOnce(json(payload()))
      .mockResolvedValueOnce(json(payload([])))
    render(<UpcomingDeparturesPage />)
    expect(screen.getByRole('status').textContent).toContain('Đang tải')
    resolveFirst?.(json({ code: 'TRIP_DATA_UNAVAILABLE', message: 'failed', fieldErrors: [] }, 503))
    await screen.findByRole('alert')
    fireEvent.click(screen.getByRole('button', { name: 'Thử lại' }))
    await screen.findByRole('alert')
    fireEvent.click(screen.getByRole('button', { name: 'Thử lại' }))
    await screen.findByText('Không có chuyến phù hợp')
  })

  it('clears protected rows and selection on 401 and ignores an older response', async () => {
    const onAccessLost = vi.fn()
    let resolveOld: ((response: Response) => void) | undefined
    fetcher.mockResolvedValueOnce(json(payload())).mockResolvedValueOnce(json(payload()))
      .mockResolvedValueOnce(json(payload()))
      .mockImplementationOnce(() => new Promise<Response>(resolve => { resolveOld = resolve }))
      .mockResolvedValueOnce(json({ code: 'UNAUTHENTICATED', message: 'expired', fieldErrors: [] }, 401))
    render(<UpcomingDeparturesPage onAccessLost={onAccessLost} />)
    await screen.findByText('Sài Gòn – Đà Lạt')
    fireEvent.click(screen.getByRole('button', { name: 'Chọn chuyến' }))
    fireEvent.click(screen.getByRole('button', { name: 'Làm mới' }))
    expect(screen.queryByText('Đã chọn chuyến')).toBeNull()
    fireEvent.change(screen.getByLabelText('Trạng thái chuyến'), { target: { value: 'Cancelled' } })
    fireEvent.click(screen.getByRole('button', { name: 'Áp dụng bộ lọc' }))
    await screen.findByText('Phiên Staff không còn hiệu lực')
    resolveOld?.(json(payload()))
    await waitFor(() => expect(screen.queryByText('Sài Gòn – Đà Lạt')).toBeNull())
    expect(screen.queryByText(firstId)).toBeNull()
    expect(onAccessLost).toHaveBeenCalledWith(401)
  })

  it('clears protected data on 403 and reports insufficient access', async () => {
    fetcher.mockResolvedValueOnce(json(payload())).mockResolvedValueOnce(json(payload()))
      .mockResolvedValueOnce(json({ code: 'ACCESS_DENIED', message: 'denied', fieldErrors: [] }, 403))
    render(<UpcomingDeparturesPage />)
    await screen.findByText('Sài Gòn – Đà Lạt')
    fireEvent.change(screen.getByLabelText('Chọn tuyến'), { target: { value: routeId } })
    fireEvent.click(screen.getByRole('button', { name: 'Làm mới' }))
    await screen.findByText('Tài khoản không có quyền Staff')
    expect(screen.queryByText('Sài Gòn – Đà Lạt')).toBeNull()
    expect(screen.getByLabelText<HTMLSelectElement>('Chọn tuyến').value).toBe('')
    expect(within(screen.getByLabelText('Chọn tuyến')).getAllByRole('option')).toHaveLength(1)
  })
})

 it('sorts by departure, collapses to the chosen Trip and opens check-in for it', async () => {
  const second = { ...base, tripId: secondId, tripCode: 'REAL-002', firstStopDepartureTime: '2026-11-20T03:00:00Z', vehicle: { ...base.vehicle, licensePlate: '29B-999.99' } }
  fetcher.mockImplementation((url: string) => Promise.resolve(json({ ...payload([second, base]), filters: requested(url) })))
  const open = vi.fn()
  render(<UpcomingDeparturesPage onOpenCheckIn={open} />)
  const rows = await screen.findAllByRole('article')
  expect(rows[0].textContent).toContain('09:00')
  fireEvent.click(within(rows[1]).getByRole('button', { name: 'Chọn chuyến' }))
  expect(screen.getAllByRole('article')).toHaveLength(1)
  expect(screen.getByRole('article').textContent).toContain('29B-999.99')
  fireEvent.click(screen.getByRole('button', { name: 'Soát vé chuyến này' }))
  expect(open).toHaveBeenCalledWith(second)
 })
