import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { UpcomingDeparturesPage } from './UpcomingDeparturesPage'

const routeId = '44444444-4444-4444-8444-444444444444'
const firstId = '11111111-1111-4111-8111-111111111111'
const secondId = '11111111-1111-4111-8111-111111111112'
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
beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date('2026-11-19T17:00:00Z'))
  fetcher.mockReset().mockResolvedValue(json(payload()))
  vi.stubGlobal('fetch', fetcher)
})
afterEach(() => vi.useRealTimers())

describe('Staff upcoming departures page', () => {
  it('loads Vietnam today and shows real Trip fields, null versus verified zero, and actual tripId selection', async () => {
    const onSelectTrip = vi.fn()
    fetcher.mockResolvedValue(json(payload([base, { ...base, tripId: secondId, tripCode: 'REAL-002',
      firstStopDepartureTime: '2026-11-20T03:00:00Z', ticketStatisticsAvailable: true,
      confirmedIssuedTicketCount: 0, checkedInTicketCount: 0 }])))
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
    expect(screen.getByText(`Đã chọn Trip ID: ${secondId}`)).toBeTruthy()
  })

  it('validates seven inclusive dates and Route UUID before requesting filters', async () => {
    render(<UpcomingDeparturesPage />)
    await screen.findByText('Sài Gòn – Đà Lạt')
    fireEvent.change(screen.getByLabelText('Đến ngày'), { target: { value: '2026-11-27' } })
    fireEvent.click(screen.getByRole('button', { name: 'Áp dụng bộ lọc' }))
    expect(screen.getByRole('alert').textContent).toContain('tối đa 7 ngày')
    expect(fetcher).toHaveBeenCalledTimes(1)
    fireEvent.change(screen.getByLabelText('Đến ngày'), { target: { value: '2026-11-26' } })
    fireEvent.change(screen.getByLabelText('Tuyến (UUID)'), { target: { value: routeId } })
    fireEvent.change(screen.getByLabelText('Trạng thái chuyến'), { target: { value: 'Cancelled' } })
    fetcher.mockResolvedValueOnce(json({ ...payload([]), filters: { fromDate: '2026-11-20', toDate: '2026-11-26', routeId, status: 'Cancelled' } }))
    fireEvent.click(screen.getByRole('button', { name: 'Áp dụng bộ lọc' }))
    await screen.findByText('Không có chuyến phù hợp')
    const url = String(fetcher.mock.calls[1][0])
    expect(url).toContain('routeId=44444444-4444-4444-8444-444444444444')
    expect(url).toContain('status=Cancelled')
  })

  it('shows loading, empty, error and retry states without inventing departures', async () => {
    let resolveFirst: ((response: Response) => void) | undefined
    fetcher.mockImplementationOnce(() => new Promise<Response>(resolve => { resolveFirst = resolve }))
      .mockResolvedValueOnce(json({ code: 'TRIP_DATA_UNAVAILABLE', message: 'failed', fieldErrors: [] }, 503))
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
    fetcher.mockResolvedValueOnce(json(payload()))
      .mockImplementationOnce(() => new Promise<Response>(resolve => { resolveOld = resolve }))
      .mockResolvedValueOnce(json({ code: 'UNAUTHENTICATED', message: 'expired', fieldErrors: [] }, 401))
    render(<UpcomingDeparturesPage onAccessLost={onAccessLost} />)
    await screen.findByText('Sài Gòn – Đà Lạt')
    fireEvent.click(screen.getByRole('button', { name: 'Chọn chuyến' }))
    fireEvent.click(screen.getByRole('button', { name: 'Làm mới' }))
    fireEvent.change(screen.getByLabelText('Trạng thái chuyến'), { target: { value: 'Cancelled' } })
    fireEvent.click(screen.getByRole('button', { name: 'Áp dụng bộ lọc' }))
    await screen.findByText('Phiên Staff không còn hiệu lực')
    resolveOld?.(json(payload()))
    await waitFor(() => expect(screen.queryByText('Sài Gòn – Đà Lạt')).toBeNull())
    expect(screen.queryByText(firstId)).toBeNull()
    expect(onAccessLost).toHaveBeenCalledWith(401)
  })

  it('clears protected data on 403 and reports insufficient access', async () => {
    fetcher.mockResolvedValueOnce(json(payload()))
      .mockResolvedValueOnce(json({ code: 'ACCESS_DENIED', message: 'denied', fieldErrors: [] }, 403))
    render(<UpcomingDeparturesPage />)
    await screen.findByText('Sài Gòn – Đà Lạt')
    fireEvent.change(screen.getByLabelText('Tuyến (UUID)'), { target: { value: routeId } })
    fireEvent.click(screen.getByRole('button', { name: 'Làm mới' }))
    await screen.findByText('Tài khoản không có quyền Staff')
    expect(screen.queryByText('Sài Gòn – Đà Lạt')).toBeNull()
    expect(screen.getByLabelText<HTMLInputElement>('Tuyến (UUID)').value).toBe('')
    expect(document.querySelectorAll('#s01-known-routes option')).toHaveLength(0)
  })
})
