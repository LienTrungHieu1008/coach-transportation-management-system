import { ApiClientError, apiRequest } from '../../../shared/api/httpClient'
import { object } from '../../../shared/api/journeyValidation'

/** UC-S02 / UC-S03 / UC-C01 — Staff lookup and check-in (contract `pa/PA5/ctms-30-31-…-proposal.md` section 3). */

export type BookingStatus = 'Pending' | 'Confirmed' | 'Expired' | 'Cancelled'
export type TicketStatus = 'Valid' | 'CheckedIn' | 'Cancelled'
export type TripStatus = 'Scheduled' | 'Departed' | 'Completed' | 'Cancelled'
export type LookupKind = 'bookingReference' | 'ticketCode' | 'contactPhone'

export type StaffTicket = { ticketCode: string; travellerName: string; seatCode: string; ticketStatus: TicketStatus }
export type LookupItem = {
  bookingId: string
  bookingReference: string
  bookingStatus: BookingStatus
  paymentStatus: string | null
  contactName: string | null
  contactPhone: string | null
  tripId: string
  boardingStopId: string
  boardingStopName: string
  alightingStopId: string
  alightingStopName: string
  plannedBoardingTime: string
  tickets: StaffTicket[]
}
export type LookupResponse = { items: LookupItem[]; truncated: boolean }
export type Eligibility = {
  eligible: true
  ticketCode: string
  ticketStatus: TicketStatus
  bookingReference: string
  bookingStatus: BookingStatus
  tripId: string
  tripStatus: TripStatus
  travellerName: string
  seatCode: string
  boardingStopId: string
  boardingStopName: string
  alightingStopId: string
  alightingStopName: string
  plannedBoardingTime: string
}
export type BookingTickets = { bookingReference: string; tripId: string; tickets: StaffTicket[] }
export type CheckInResult = {
  ticketCode: string
  ticketStatus: 'CheckedIn'
  bookingReference: string
  tripId: string
  checkedInAt: string
  checkedInByStaffId: string
}

const UUID = /^[\da-f]{8}-[\da-f]{4}-[\da-f]{4}-[\da-f]{4}-[\da-f]{12}$/i
const CODE = /^[A-Za-z0-9-]{1,64}$/
const PHONE = /^\+?[0-9]{8,15}$/
const INSTANT = /^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(?:\.\d{1,9})?Z$/

const uuid = (value: unknown): value is string => typeof value === 'string' && UUID.test(value)
const text = (value: unknown): value is string => typeof value === 'string' && value.trim().length > 0
const optionalText = (value: unknown): value is string | null => value === null || typeof value === 'string'
const instant = (value: unknown): value is string =>
  typeof value === 'string' && INSTANT.test(value) && Number.isFinite(Date.parse(value))
const oneOf = <T extends string>(options: readonly T[]) => (value: unknown): value is T =>
  options.some(option => option === value)
const bookingStatus = oneOf<BookingStatus>(['Pending', 'Confirmed', 'Expired', 'Cancelled'])
const ticketStatus = oneOf<TicketStatus>(['Valid', 'CheckedIn', 'Cancelled'])
const tripStatus = oneOf<TripStatus>(['Scheduled', 'Departed', 'Completed', 'Cancelled'])

function ticket(value: unknown): value is StaffTicket {
  return object(value) && text(value.ticketCode) && text(value.travellerName) && text(value.seatCode)
    && ticketStatus(value.ticketStatus)
}

function lookupItem(value: unknown): value is LookupItem {
  return object(value) && uuid(value.bookingId) && text(value.bookingReference) && bookingStatus(value.bookingStatus)
    && optionalText(value.paymentStatus) && optionalText(value.contactName) && optionalText(value.contactPhone)
    && uuid(value.tripId) && uuid(value.boardingStopId) && text(value.boardingStopName)
    && uuid(value.alightingStopId) && text(value.alightingStopName) && instant(value.plannedBoardingTime)
    && Array.isArray(value.tickets) && value.tickets.every(ticket)
}

function lookupResponse(value: unknown): value is LookupResponse {
  if (!object(value) || typeof value.truncated !== 'boolean' || !Array.isArray(value.items)
    || !value.items.every(lookupItem)) return false
  const ids = value.items.map((item: LookupItem) => item.bookingId)
  return new Set(ids).size === ids.length
}

function eligibility(value: unknown, tripId: string, code: string): value is Eligibility {
  return object(value) && value.eligible === true && text(value.ticketCode)
    && value.ticketCode.toUpperCase() === code && ticketStatus(value.ticketStatus)
    && text(value.bookingReference) && bookingStatus(value.bookingStatus)
    && uuid(value.tripId) && value.tripId.toLowerCase() === tripId && tripStatus(value.tripStatus)
    && text(value.travellerName) && text(value.seatCode) && uuid(value.boardingStopId) && text(value.boardingStopName)
    && uuid(value.alightingStopId) && text(value.alightingStopName) && instant(value.plannedBoardingTime)
}

function bookingTickets(value: unknown, tripId: string): value is BookingTickets {
  return object(value) && text(value.bookingReference) && uuid(value.tripId) && value.tripId.toLowerCase() === tripId
    && Array.isArray(value.tickets) && value.tickets.every(ticket)
}

function checkInResult(value: unknown, tripId: string, code: string): value is CheckInResult {
  return object(value) && text(value.ticketCode) && value.ticketCode.toUpperCase() === code
    && value.ticketStatus === 'CheckedIn' && text(value.bookingReference)
    && uuid(value.tripId) && value.tripId.toLowerCase() === tripId
    && instant(value.checkedInAt) && uuid(value.checkedInByStaffId)
}

/** Same normalisation the backend applies: drop spaces, dots and dashes in phone numbers. */
export function normalizePhone(value: string): string {
  return value.replace(/[\s.-]/g, '')
}

/** Client-side check before calling the API; the backend repeats every rule. */
export function validateLookup(kind: LookupKind, raw: string): string | null {
  const value = raw.trim()
  if (!value) return 'Nhập một giá trị để tra cứu.'
  if (kind === 'contactPhone') {
    return PHONE.test(normalizePhone(value)) ? null : 'Số điện thoại gồm 8–15 chữ số, có thể bắt đầu bằng +.'
  }
  return CODE.test(value) ? null : 'Mã chỉ gồm chữ, số hoặc dấu gạch nối, tối đa 64 ký tự.'
}

export function validateTripId(raw: string): string | null {
  return UUID.test(raw.trim()) ? null : 'Mã chuyến phải là UUID hợp lệ (36 ký tự).'
}

export function validateCode(raw: string): string | null {
  return CODE.test(raw.trim()) ? null : 'Mã chỉ gồm chữ, số hoặc dấu gạch nối, tối đa 64 ký tự.'
}

export async function lookupBookings(kind: LookupKind, raw: string, signal?: AbortSignal): Promise<LookupResponse> {
  const invalid = validateLookup(kind, raw)
  if (invalid) throw new Error(invalid)
  const value = kind === 'contactPhone' ? normalizePhone(raw.trim()) : raw.trim()
  return apiRequest<LookupResponse>(`/api/v1/staff/booking-lookup?${new URLSearchParams({ [kind]: value })}`, {
    method: 'GET',
    signal,
    guard: lookupResponse,
  })
}

const tripPath = (tripId: string) => `/api/v1/staff/trips/${encodeURIComponent(tripId.trim().toLowerCase())}`

export async function checkEligibility(tripId: string, code: string, signal?: AbortSignal): Promise<Eligibility> {
  const trip = tripId.trim().toLowerCase()
  const ticketCode = code.trim().toUpperCase()
  return apiRequest<Eligibility>(`${tripPath(trip)}/tickets/${encodeURIComponent(ticketCode)}/check-in-eligibility`, {
    method: 'GET',
    signal,
    guard: (value): value is Eligibility => eligibility(value, trip, ticketCode),
  })
}

export async function getBookingTickets(tripId: string, reference: string, signal?: AbortSignal): Promise<BookingTickets> {
  const trip = tripId.trim().toLowerCase()
  return apiRequest<BookingTickets>(
    `${tripPath(trip)}/bookings/${encodeURIComponent(reference.trim().toUpperCase())}/tickets`, {
      method: 'GET',
      signal,
      guard: (value): value is BookingTickets => bookingTickets(value, trip),
    })
}

export async function confirmCheckIn(tripId: string, code: string, reviewedBoardingStopId: string,
  signal?: AbortSignal): Promise<CheckInResult> {
  const trip = tripId.trim().toLowerCase()
  const ticketCode = code.trim().toUpperCase()
  return apiRequest<CheckInResult>(`${tripPath(trip)}/check-ins`, {
    method: 'POST',
    body: { ticketCode, reviewedBoardingStopId },
    signal,
    guard: (value): value is CheckInResult => checkInResult(value, trip, ticketCode),
  })
}

/** `checkedInAt` of the existing check-in, sent with `409 ALREADY_CHECKED_IN` (contract 3.4). */
export function existingCheckInTime(error: unknown): string | null {
  if (!(error instanceof ApiClientError) || error.body?.code !== 'ALREADY_CHECKED_IN') return null
  const value: unknown = (error.body as unknown as Record<string, unknown>).checkedInAt
  return instant(value) ? value : null
}
