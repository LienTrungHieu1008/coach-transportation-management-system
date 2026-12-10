import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { useSession } from '../session/sessionContext'
import { subscribeSessionLifecycle } from '../session/sessionEvents'
import { BookingDraftContext, type BookingDraftContextValue } from './bookingDraftContext'
import type { BookingConfirmRequest, BookingConfirmResponse, SeatHoldDraft } from './bookingHandoffTypes'

type ScopedBookingState = {
  /** null means guest-created draft (eligible to carry over into the first login). */
  ownerAccountId: string | null
  draft: SeatHoldDraft | null
  lastBooking: BookingConfirmResponse | null
}

const EMPTY_STATE: ScopedBookingState = {
  ownerAccountId: null,
  draft: null,
  lastBooking: null,
}

export function BookingDraftProvider({ children }: { children: ReactNode }) {
  const session = useSession()
  const currentAccountId = session.user?.accountId ?? null
  const [state, setState] = useState<ScopedBookingState>(EMPTY_STATE)

  const confirmation = useRef<{ accountId: string | null; payload: string; key: string } | null>(null)

  useEffect(() => {
    return subscribeSessionLifecycle(event => {
      if (event.type === 'logout' || (event.type === 'authenticated'
          && confirmation.current?.accountId !== event.accountId)) confirmation.current = null
      setState(current => {
        if (event.type === 'logout') {
          return EMPTY_STATE
        }
        if (event.type === 'expired') {
          // Hide confirmed booking immediately when session expires, while keeping the draft
          // bound to ownerAccountId so only the same account can resume it after re-login.
          return { ...current, lastBooking: null }
        }
        if (event.type === 'authenticated') {
          // Guest -> login: bind guest draft to the newly logged-in account.
          if (current.ownerAccountId === null) {
            return { ...current, ownerAccountId: event.accountId }
          }
          // Account switch (Account A -> Account B): never leak Account A's draft or booking.
          if (current.ownerAccountId !== event.accountId) {
            return { ownerAccountId: event.accountId, draft: null, lastBooking: null }
          }
          return current
        }
        return current
      })
    })
  }, [])

  const setDraft = useCallback(
    (next: SeatHoldDraft | null) => {
      confirmation.current = null
      setState(current => ({
        ownerAccountId: currentAccountId,
        draft: next,
        lastBooking: next !== null ? null : current.lastBooking,
      }))
    },
    [currentAccountId],
  )

  const updateTravellerName = useCallback((physicalSeatId: string, travellerName: string) => {
    confirmation.current = null
    setState(current => {
      if (!current.draft) return current
      return {
        ...current,
        draft: {
          ...current.draft,
          seats: current.draft.seats.map(seat =>
            seat.physicalSeatId === physicalSeatId ? { ...seat, travellerName } : seat,
          ),
        },
      }
    })
  }, [])

  const removeSeat = useCallback((physicalSeatId: string) => {
    confirmation.current = null
    setState(current => {
      if (!current.draft) return current
      const remaining = current.draft.seats.filter(seat => seat.physicalSeatId !== physicalSeatId)
      return {
        ...current,
        draft: remaining.length ? { ...current.draft, seats: remaining } : null,
      }
    })
  }, [])

  const keyFor = useCallback((request: BookingConfirmRequest) => {
    const payload = JSON.stringify(request)
    if (confirmation.current?.accountId !== currentAccountId || confirmation.current?.payload !== payload) {
      confirmation.current = { accountId: currentAccountId, payload, key: crypto.randomUUID() }
    }
    return confirmation.current.key
  }, [currentAccountId])

  const clearDraft = useCallback(() => {
    setState(current => ({ ...current, draft: null }))
  }, [])

  const setLastBooking = useCallback(
    (booking: BookingConfirmResponse | null) => {
      setState(current => ({
        ...current,
        ownerAccountId: booking ? currentAccountId : current.ownerAccountId,
        lastBooking: booking,
      }))
    },
    [currentAccountId],
  )

  const value = useMemo<BookingDraftContextValue>(
    () => ({
      draft: state.draft,
      lastBooking: state.lastBooking,
      setDraft,
      updateTravellerName,
      removeSeat,
      keyFor,
      clearDraft,
      setLastBooking,
    }),
    [state.draft, state.lastBooking, setDraft, updateTravellerName, removeSeat, keyFor, clearDraft, setLastBooking],
  )

  return <BookingDraftContext.Provider value={value}>{children}</BookingDraftContext.Provider>
}
