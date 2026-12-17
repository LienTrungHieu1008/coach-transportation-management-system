import { apiRequest } from '../../../shared/api/httpClient'
import { object } from '../../../shared/api/journeyValidation'

export type TripStatus = 'Scheduled' | 'Departed' | 'Completed' | 'Cancelled'
export type UpcomingFilters = { fromDate: string; toDate: string; routeId: string | null; status: TripStatus | null }
export type UpcomingItem = {
  tripId: string
  tripCode: string | null
  route: { routeId: string; routeCode: string; routeName: string }
  firstStopDepartureTime: string
  vehicle: { vehicleId: string; vehicleCode: string; licensePlate: string }
  status: TripStatus
  confirmedIssuedTicketCount: number | null
  checkedInTicketCount: number | null
  ticketStatisticsAvailable: boolean
}
export type UpcomingResponse = { items: UpcomingItem[]; filters: UpcomingFilters; serverTime: string }

const uuid = (value: unknown): value is string => typeof value === 'string' && /^[\da-f]{8}-[\da-f]{4}-[\da-f]{4}-[\da-f]{4}-[\da-f]{12}$/i.test(value)
const text = (value: unknown): value is string => typeof value === 'string' && value.trim().length > 0
const instant = (value: unknown): value is string => typeof value === 'string' && /^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(?:\.\d{1,9})?Z$/.test(value) && Number.isFinite(Date.parse(value))
const count = (value: unknown): value is number => typeof value === 'number' && Number.isSafeInteger(value) && value >= 0
const statuses = ['Scheduled', 'Departed', 'Completed', 'Cancelled'] as const
const status = (value: unknown): value is TripStatus => statuses.some(option => option === value)

export function vietnamToday(date = new Date()): string {
  const parts = new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Ho_Chi_Minh', year: 'numeric', month: '2-digit', day: '2-digit' }).formatToParts(date)
  return ['year', 'month', 'day'].map(type => parts.find(part => part.type === type)?.value).join('-')
}

function calendarDay(value: string): number | null {
  if (!/^\d{4}-\d\d-\d\d$/.test(value)) return null
  const [year, month, day] = value.split('-').map(Number)
  const date = new Date(0)
  date.setUTCFullYear(year, month - 1, day)
  return date.toISOString().slice(0, 10) === value ? date.getTime() : null
}

export function validateFilters(filters: UpcomingFilters): string | null {
  const from = calendarDay(filters.fromDate)
  const to = calendarDay(filters.toDate)
  if (from === null || to === null) return 'Chọn đủ hai ngày hợp lệ.'
  if (to < from || to - from > 6 * 86_400_000) return 'Khoảng ngày tối đa 7 ngày, tính cả ngày đầu và ngày cuối.'
  if (filters.routeId !== null && !uuid(filters.routeId)) return 'Mã tuyến phải là UUID hợp lệ.'
  if (filters.status !== null && !status(filters.status)) return 'Trạng thái chuyến không hợp lệ.'
  return null
}

function item(value: unknown): value is UpcomingItem {
  if (!object(value) || !uuid(value.tripId) || !(value.tripCode === null || text(value.tripCode))
    || !object(value.route) || !uuid(value.route.routeId) || !text(value.route.routeCode) || !text(value.route.routeName)
    || !instant(value.firstStopDepartureTime) || !object(value.vehicle) || !uuid(value.vehicle.vehicleId)
    || !text(value.vehicle.vehicleCode) || !text(value.vehicle.licensePlate) || !status(value.status)
    || typeof value.ticketStatisticsAvailable !== 'boolean') return false
  if (!value.ticketStatisticsAvailable) return value.confirmedIssuedTicketCount === null && value.checkedInTicketCount === null
  return count(value.confirmedIssuedTicketCount) && count(value.checkedInTicketCount)
    && value.checkedInTicketCount <= value.confirmedIssuedTicketCount
}

function response(value: unknown, requested: UpcomingFilters): value is UpcomingResponse {
  if (!object(value) || !Array.isArray(value.items) || !value.items.every(item) || !instant(value.serverTime)
    || !object(value.filters) || value.filters.fromDate !== requested.fromDate || value.filters.toDate !== requested.toDate
    || value.filters.routeId !== requested.routeId || value.filters.status !== requested.status) return false
  const ids = value.items.map((row: UpcomingItem) => row.tripId)
  return new Set(ids).size === ids.length
}

export async function getUpcomingDepartures(filters: UpcomingFilters, signal?: AbortSignal): Promise<UpcomingResponse> {
  const invalid = validateFilters(filters)
  if (invalid) throw new Error(invalid)
  const query = new URLSearchParams({ fromDate: filters.fromDate, toDate: filters.toDate })
  if (filters.routeId) query.set('routeId', filters.routeId)
  if (filters.status) query.set('status', filters.status)
  return apiRequest<UpcomingResponse>(`/api/v1/staff/upcoming-departures?${query}`, {
    method: 'GET',
    signal,
    guard: (value): value is UpcomingResponse => response(value, filters),
  })
}
