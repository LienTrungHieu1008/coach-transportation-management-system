import { createContext, useContext } from 'react'
import type { BookingConfirmRequest, BookingConfirmResponse, SeatHoldDraft } from './bookingHandoffTypes'

export type BookingDraftContextValue = {
  draft: SeatHoldDraft | null
  lastBooking: BookingConfirmResponse | null
  setDraft: (draft: SeatHoldDraft | null) => void
  updateTravellerName: (physicalSeatId: string, travellerName: string) => void
  removeSeat: (physicalSeatId: string) => void
  keyFor: (request: BookingConfirmRequest) => string
  clearDraft: () => void
  setLastBooking: (booking: BookingConfirmResponse | null) => void
}

export const BookingDraftContext = createContext<BookingDraftContextValue | null>(null)

export function useBookingDraft(): BookingDraftContextValue {
  const ctx = useContext(BookingDraftContext)
  if (!ctx) {
    throw new Error('useBookingDraft must be used within a BookingDraftProvider')
  }
  return ctx
}
