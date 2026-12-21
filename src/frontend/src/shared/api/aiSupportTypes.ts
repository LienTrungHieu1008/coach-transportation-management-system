import type { AiConversationTurn } from './aiTypes'

export type SupportStatus = 'Success' | 'Clarification' | 'Fallback'

export type SupportTripStop = {
  id: string
  name: string | null
  index: number
  plannedArrivalTime: string | null
  plannedDepartureTime: string | null
}

export type SupportTripFare = {
  fromStopId: string
  toStopId: string
  fareAmountVnd: number
}

export type PublicTripFactsDto = {
  tripId: string
  status: string | null
  routeName: string | null
  vehicleType: string | null
  bookingClosesAt: string | null
  bookingReasons: string[]
  stops: SupportTripStop[]
  fares: SupportTripFare[]
}

export type SeatTicketDto = {
  seatLabel: string
  ticketStatus: string | null
}

export type OwnedBookingFactsDto = {
  bookingReference: string
  routeName: string
  fromStopName: string
  toStopName: string
  boardingTime: string
  alightingTime: string
  bookingStatus: string
  paymentStatus: string | null
  refundStatuses: string[]
  reconciliationStatuses: string[]
  seats: SeatTicketDto[]
}

export type CustomerSupportRequest = {
  message: string
  tripId?: string | null
  bookingReference?: string | null
  history?: AiConversationTurn[]
}

export type CustomerSupportResponse = {
  requestId: string
  status: SupportStatus
  sourceType: string
  sourceRef: string
  topic?: string | null
  topicLabel?: string | null
  answer: string
  reason?: string | null
  understoodSummary?: string | null
  missingReferenceType?: string | null
  contactChannel?: string | null
  suggestedUseCase?: string | null
  publicTripFacts?: PublicTripFactsDto | null
  bookingFacts?: OwnedBookingFactsDto | null
}

export type SupportFallbackPayload = {
  code: string
  message: string
  requestId?: string
  status?: 'Fallback'
  reason?: string
  suggestedUseCase?: string | null
  retryAfterSeconds?: number | null
}

function isObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

function isOptionalString(value: unknown): value is string | null | undefined {
  return value === undefined || value === null || typeof value === 'string'
}

function isStringArray(value: unknown): value is string[] {
  return Array.isArray(value) && value.every(item => typeof item === 'string')
}

function isSupportTripStop(value: unknown): value is SupportTripStop {
  return (
    isObject(value) &&
    typeof value.id === 'string' &&
    isOptionalString(value.name) &&
    typeof value.index === 'number' &&
    isOptionalString(value.plannedArrivalTime) &&
    isOptionalString(value.plannedDepartureTime)
  )
}

function isSupportTripFare(value: unknown): value is SupportTripFare {
  return (
    isObject(value) &&
    typeof value.fromStopId === 'string' &&
    typeof value.toStopId === 'string' &&
    typeof value.fareAmountVnd === 'number'
  )
}

function isPublicTripFacts(value: unknown): value is PublicTripFactsDto {
  return (
    isObject(value) &&
    typeof value.tripId === 'string' &&
    isOptionalString(value.status) &&
    isOptionalString(value.routeName) &&
    isOptionalString(value.vehicleType) &&
    isOptionalString(value.bookingClosesAt) &&
    isStringArray(value.bookingReasons) &&
    Array.isArray(value.stops) &&
    value.stops.every(isSupportTripStop) &&
    Array.isArray(value.fares) &&
    value.fares.every(isSupportTripFare)
  )
}

function isSeatTicket(value: unknown): value is SeatTicketDto {
  return (
    isObject(value) &&
    typeof value.seatLabel === 'string' &&
    isOptionalString(value.ticketStatus)
  )
}

function isOwnedBookingFacts(value: unknown): value is OwnedBookingFactsDto {
  return (
    isObject(value) &&
    typeof value.bookingReference === 'string' &&
    typeof value.routeName === 'string' &&
    typeof value.fromStopName === 'string' &&
    typeof value.toStopName === 'string' &&
    typeof value.boardingTime === 'string' &&
    typeof value.alightingTime === 'string' &&
    typeof value.bookingStatus === 'string' &&
    isOptionalString(value.paymentStatus) &&
    isStringArray(value.refundStatuses) &&
    isStringArray(value.reconciliationStatuses) &&
    Array.isArray(value.seats) &&
    value.seats.every(isSeatTicket)
  )
}

export function isCustomerSupportResponse(value: unknown): value is CustomerSupportResponse {
  if (!isObject(value)) return false
  if (
    typeof value.requestId !== 'string' ||
    (value.status !== 'Success' && value.status !== 'Clarification' && value.status !== 'Fallback') ||
    typeof value.sourceType !== 'string' ||
    typeof value.sourceRef !== 'string' ||
    typeof value.answer !== 'string'
  ) {
    return false
  }
  if (
    !isOptionalString(value.topic) ||
    !isOptionalString(value.topicLabel) ||
    !isOptionalString(value.reason) ||
    !isOptionalString(value.understoodSummary) ||
    !isOptionalString(value.missingReferenceType) ||
    !isOptionalString(value.contactChannel) ||
    !isOptionalString(value.suggestedUseCase)
  ) {
    return false
  }
  if (value.publicTripFacts !== undefined && value.publicTripFacts !== null && !isPublicTripFacts(value.publicTripFacts)) {
    return false
  }
  if (value.bookingFacts !== undefined && value.bookingFacts !== null && !isOwnedBookingFacts(value.bookingFacts)) {
    return false
  }
  return true
}

export function extractSupportFallbackPayload(body: unknown): SupportFallbackPayload | null {
  if (!isObject(body) || typeof body.code !== 'string' || typeof body.message !== 'string') {
    return null
  }
  return {
    code: body.code,
    message: body.message,
    requestId: typeof body.requestId === 'string' ? body.requestId : undefined,
    status: body.status === 'Fallback' ? 'Fallback' : undefined,
    reason: typeof body.reason === 'string' ? body.reason : undefined,
    suggestedUseCase: isOptionalString(body.suggestedUseCase) ? body.suggestedUseCase : undefined,
    retryAfterSeconds: typeof body.retryAfterSeconds === 'number' ? body.retryAfterSeconds : undefined,
  }
}
