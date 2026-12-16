export const MAX_BOOKING_SEATS = 6

export type SelectedSeatDraft = {
  physicalSeatId: string
  label: string
  deck: number
  travellerName: string
}

export type SeatHoldDraft = {
  tripId: string
  routeName: string
  fromStopId: string
  fromStopName: string
  toStopId: string
  toStopName: string
  boardingTime: string | null
  alightingTime: string | null
  farePerSeatVnd: number | null
  bookingClosesAt: string
  seats: SelectedSeatDraft[]
  capturedAt: string
}

export type BookingSeatInput = {
  physicalSeatId: string
  travellerName: string
}

export type BookingPreviewRequest = {
  tripId: string
  fromStopId: string
  toStopId: string
  seats: BookingSeatInput[]
}

export type BookingPreviewSeat = {
  physicalSeatId: string
  label: string
  travellerName: string
  fareAmountVnd: number
}

export type BookingPreviewResponse = {
  tripId: string
  fromStopId: string
  toStopId: string
  boardingTime: string
  alightingTime: string
  contactFullName: string
  contactEmail: string | null
  contactPhone: string | null
  seats: BookingPreviewSeat[]
  totalAmountVnd: number
  serverTime: string
}

export type BookingConfirmRequest = BookingPreviewRequest & {
  expectedTotalAmountVnd: number
}

export type BookingConfirmResponse = {
  bookingId: string
  bookingReference: string
  status: 'Pending' | 'Confirmed' | 'Expired' | 'Cancelled'
  totalAmountVnd: number
  serverTime: string
  expiresAt: string
}

export type HoldErrorCategory =
  | 'unauthenticated'
  | 'forbidden'
  | 'csrf'
  | 'price_changed'
  | 'seat_conflict'
  | 'trip_not_bookable'
  | 'idempotency_conflict'
  | 'validation'
  | 'unavailable'
  | 'unknown'
