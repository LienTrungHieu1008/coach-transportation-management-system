import { act, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { journeyApi, JourneyApiError } from '../../shared/api/journey'
import type { SeatAvailability } from '../../shared/api/journeyTypes'
import { availability } from '../../test/journeyFixtures'
import { SeatsPage } from './JourneyPages'

const selection = { tripId: availability.tripId, fromStopId: availability.fromStopId, toStopId: availability.toStopId }
const notBookable = new JourneyApiError('Chuyến xe đã đóng bán', 409, { code: 'TRIP_NOT_BOOKABLE', message: 'Chuyến xe đã đóng bán', fieldErrors: [] })
const flush = () => act(async () => { await Promise.resolve(); await Promise.resolve() })
const seatImages = () => screen.queryAllByRole('img', { name: /^Ghế / })
const open = { ...availability, bookingClosesAt: '2026-11-21T01:30:00Z', seats: availability.seats.map(s => ({ ...s, expiresAt: null })) }

beforeEach(() => {
  vi.useFakeTimers(); vi.setSystemTime(new Date('2026-11-20T02:00:00Z'))
  vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('visible')
})
afterEach(() => { vi.useRealTimers(); vi.restoreAllMocks() })

describe('B02: seat page after a non-retryable rejection', () => {
  it('keeps the seat map hidden while the next poll is in flight', async () => {
    vi.spyOn(journeyApi, 'getSeatAvailability')
      .mockResolvedValueOnce({ ...open, serverTime: '2026-11-20T02:00:00Z' })
      .mockRejectedValueOnce(notBookable)
      .mockImplementation(() => new Promise<SeatAvailability>(() => {}))
    render(<SeatsPage selection={selection} onNavigate={() => {}}/>); await flush()
    expect(seatImages()).toHaveLength(2)

    await act(async () => vi.advanceTimersByTime(15000)); await flush()
    expect(screen.getByRole('heading', { name: 'Chuyến không còn mở bán' })).toBeTruthy()
    expect(seatImages()).toHaveLength(0)

    await act(async () => vi.advanceTimersByTime(15000)); await flush()
    expect(seatImages()).toHaveLength(0)
    expect(screen.getByRole('heading', { name: 'Chuyến không còn mở bán' })).toBeTruthy()
    expect(screen.queryByText(/Đang xác minh lại/)).toBeNull()
  })
  it('restores the map only after a fresh response following a 409', async () => {
    vi.spyOn(journeyApi, 'getSeatAvailability')
      .mockResolvedValueOnce({ ...open, serverTime: '2026-11-20T02:00:00Z' })
      .mockRejectedValueOnce(notBookable)
      .mockRejectedValueOnce(new JourneyApiError('Chưa xác minh được ghế', 503, null))
      .mockResolvedValueOnce({ ...open, serverTime: open.bookingClosesAt })
      .mockResolvedValue({ ...open, serverTime: '2026-11-20T02:01:00Z' })
    render(<SeatsPage selection={selection} onNavigate={() => {}}/>); await flush()
    expect(seatImages()).toHaveLength(2)
    await act(async () => vi.advanceTimersByTime(15000)); await flush()
    expect(seatImages()).toHaveLength(0)
    await act(async () => vi.advanceTimersByTime(15000)); await flush()
    expect(seatImages()).toHaveLength(0)
    expect(screen.getByRole('button', { name: 'Thử lại' })).toBeTruthy()
    await act(async () => vi.advanceTimersByTime(15000)); await flush()
    expect(seatImages()).toHaveLength(0)
    await act(async () => vi.advanceTimersByTime(15000)); await flush()
    expect(seatImages()).toHaveLength(2)
    expect(screen.queryByRole('alert')).toBeNull()
  })
  it('does not show the stale-data notice when initial load fails before any map was loaded', async () => {
    vi.spyOn(journeyApi, 'getSeatAvailability')
      .mockRejectedValueOnce(new JourneyApiError('Chưa xác minh được ghế', 503, { code: 'AVAILABILITY_UNAVAILABLE', message: 'Unavailable', fieldErrors: [] }))
    render(<SeatsPage selection={selection} onNavigate={() => {}} />); await flush()
    expect(screen.getByRole('alert')).toBeTruthy()
    expect(screen.queryByText(/Đang xác minh lại/)).toBeNull()
  })

  it('permanently removes a selected seat when refresh marks it UNAVAILABLE even if it becomes FREE later', async () => {
    const a1Taken: SeatAvailability = {
      ...open,
      serverTime: '2026-11-20T02:00:15Z',
      seats: open.seats.map(s =>
        s.physicalSeatId === open.layout.seats[0].physicalSeatId
          ? { ...s, status: 'UNAVAILABLE' as const }
          : s,
      ),
    }
    const a1FreeAgain: SeatAvailability = {
      ...open,
      serverTime: '2026-11-20T02:00:30Z',
    }
    vi.spyOn(journeyApi, 'getSeatAvailability')
      .mockResolvedValueOnce({ ...open, serverTime: '2026-11-20T02:00:00Z' })
      .mockResolvedValueOnce(a1Taken)
      .mockResolvedValueOnce(a1FreeAgain)

    render(<SeatsPage selection={selection} onNavigate={() => {}} onContinueToHold={() => {}} />)
    await flush()

    fireEvent.click(screen.getByRole('button', { name: 'Chọn ghế A1' }))
    expect(screen.getByRole('button', { name: 'Đã chọn A1' }).getAttribute('aria-pressed')).toBe('true')

    // Poll 2: A1 becomes UNAVAILABLE -> permanently dropped from selectedIds.
    await act(async () => vi.advanceTimersByTime(15000)); await flush()
    expect(screen.getByText(/Một số ghế bạn chọn không còn trống/)).toBeTruthy()

    // Poll 3: A1 becomes FREE again -> must NOT resurrect as selected.
    await act(async () => vi.advanceTimersByTime(15000)); await flush()
    const pickA1 = screen.getByRole('button', { name: 'Chọn ghế A1' })
    expect(pickA1.getAttribute('aria-pressed')).toBe('false')
    expect(screen.getByText('Đã chọn: 0/6 ghế')).toBeTruthy()
  })

  it('blocks Tiếp tục giữ ghế while seat data is refreshing or stale', async () => {
    let resolveRefresh: ((value: SeatAvailability) => void) | undefined
    vi.spyOn(journeyApi, 'getSeatAvailability')
      .mockResolvedValueOnce({ ...open, serverTime: '2026-11-20T02:00:00Z' })
      .mockImplementationOnce(() => new Promise<SeatAvailability>(r => { resolveRefresh = r }))

    render(<SeatsPage selection={selection} onNavigate={() => {}} onContinueToHold={() => {}} />)
    await flush()

    const continueBtn = screen.getByRole<HTMLButtonElement>('button', { name: /Tiếp tục giữ ghế/ })
    expect(continueBtn.disabled).toBe(true)

    fireEvent.click(screen.getByRole('button', { name: 'Chọn ghế A1' }))
    expect(continueBtn.disabled).toBe(false)

    // Trigger refresh -> while loading, continuation must be blocked.
    fireEvent.click(screen.getByRole('button', { name: /Làm mới tình trạng ghế/ }))
    expect(continueBtn.disabled).toBe(true)

    await act(async () => resolveRefresh?.({ ...open, serverTime: '2026-11-20T02:00:10Z' }))
    await flush()
    expect(continueBtn.disabled).toBe(false)
  })
})
