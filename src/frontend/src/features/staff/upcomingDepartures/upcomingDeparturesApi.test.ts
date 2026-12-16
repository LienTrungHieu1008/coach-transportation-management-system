import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { getUpcomingDepartures, validateFilters, vietnamToday } from './upcomingDeparturesApi'

const routeId = '44444444-4444-4444-8444-444444444444'
const tripId = '11111111-1111-4111-8111-111111111111'
const item = {
  tripId, tripCode: null, route: { routeId, routeCode: 'DEMO-ABC', routeName: 'Tuyến thử' },
  firstStopDepartureTime: '2026-11-20T02:00:00Z',
  vehicle: { vehicleId: '66666666-6666-4666-8666-666666666666', vehicleCode: 'BUS-01', licensePlate: '47B-123.45' },
  status: 'Scheduled', confirmedIssuedTicketCount: null, checkedInTicketCount: null, ticketStatisticsAvailable: false,
}
const filters = { fromDate: '2026-11-20', toDate: '2026-11-20', routeId: null, status: null }
const payload = { items: [item], filters, serverTime: '2026-11-20T00:00:00Z' }
beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date('2026-11-20T00:00:00Z'))
})
afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
})

describe('Staff upcoming departures API', () => {
  it('uses the Vietnam calendar date at the UTC boundary', () => {
    expect(vietnamToday(new Date('2026-12-06T17:00:00Z'))).toBe('2026-12-07')
  })

  it('accepts seven inclusive calendar days and rejects reversed, eight-day and malformed filters', () => {
    expect(validateFilters({ ...filters, toDate: '2026-11-26' })).toBeNull()
    expect(validateFilters({ ...filters, toDate: '2026-11-27' })).toMatch(/7 ngày/)
    expect(validateFilters({ ...filters, fromDate: '2026-11-21', toDate: '2026-11-20' })).toMatch(/7 ngày/)
    expect(validateFilters({ ...filters, fromDate: '2026-02-30' })).not.toBeNull()
    expect(validateFilters({ ...filters, routeId: 'not-a-uuid' })).toMatch(/UUID/)
    expect(validateFilters({ ...filters, fromDate: '0001-01-01', toDate: '0001-01-01' })).toBeNull()
  })

  it('requests the real protected endpoint with same-origin credentials and accepts unavailable counts', async () => {
    const fetcher = vi.fn().mockResolvedValue(new Response(JSON.stringify(payload)))
    vi.stubGlobal('fetch', fetcher)
    await expect(getUpcomingDepartures(filters)).resolves.toEqual(payload)
    expect(fetcher).toHaveBeenCalledWith('/api/v1/staff/upcoming-departures?fromDate=2026-11-20&toDate=2026-11-20',
      expect.objectContaining({ method: 'GET', credentials: 'same-origin', cache: 'no-store' }))
  })

  it('accepts verified zero Ticket counts but rejects fabricated zero when unavailable', async () => {
    const fetcher = vi.fn()
    vi.stubGlobal('fetch', fetcher)
    fetcher.mockResolvedValueOnce(new Response(JSON.stringify({ ...payload, items: [{ ...item, ticketStatisticsAvailable: true, confirmedIssuedTicketCount: 0, checkedInTicketCount: 0 }] })))
    expect((await getUpcomingDepartures(filters)).items[0].confirmedIssuedTicketCount).toBe(0)
    fetcher.mockResolvedValueOnce(new Response(JSON.stringify({ ...payload, items: [{ ...item, confirmedIssuedTicketCount: 0, checkedInTicketCount: 0 }] })))
    await expect(getUpcomingDepartures(filters)).rejects.toThrow(/không hợp lệ/)
  })

  it('preserves HTTP status for authorization and rejects a mismatched filter echo', async () => {
    const fetcher = vi.fn()
    vi.stubGlobal('fetch', fetcher)
    fetcher.mockResolvedValueOnce(new Response(JSON.stringify({ code: 'ACCESS_DENIED', message: 'denied', fieldErrors: [] }), { status: 403 }))
    await expect(getUpcomingDepartures(filters)).rejects.toMatchObject({ status: 403 })
    fetcher.mockResolvedValueOnce(new Response(JSON.stringify({ ...payload, filters: { ...filters, toDate: '2026-11-21' } })))
    await expect(getUpcomingDepartures(filters)).rejects.toThrow(/không hợp lệ/)
  })
})
