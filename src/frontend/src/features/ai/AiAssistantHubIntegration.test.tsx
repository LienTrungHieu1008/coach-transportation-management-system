import { fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import App from '../../App'
import { csrfManager } from '../../shared/api/httpClient'
import { details, response, stops, trip } from '../../test/journeyFixtures'

const fetcher = vi.fn()

beforeEach(() => {
  csrfManager.clearToken()
  window.location.hash = '#home'
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date(details.serverTime))

  fetcher.mockReset().mockImplementation(async (input: string) => {
    const url = new URL(input, 'http://localhost')
    if (url.pathname === '/api/health') return response({ status: 'UP' })
    if (url.pathname === '/api/v1/auth/session') return response({ code: 'UNAUTHENTICATED', message: 'No session', fieldErrors: [] }, 401)
    if (url.pathname === '/api/session/csrf') return response({ headerName: 'X-CSRF-TOKEN', token: 'csrf-hub-1' })
    if (url.pathname === '/api/v1/stops') return response({ items: stops, serverTime: details.serverTime })
    if (url.pathname === '/api/v1/ai/trip-recommendations') {
      return response({
        requestId: 'req-p11-hub',
        status: 'Success',
        sourceType: 'TRIP_QUERY_PORT',
        sourceRef: 'UC-P11',
        message: 'Tìm thấy 1 chuyến phù hợp.',
        appliedCriteria: {
          fromStopId: stops[0].id,
          fromStopName: stops[0].name,
          toStopId: stops[1].id,
          toStopName: stops[1].name,
          boardingDate: '2026-11-20',
          earliestBoardingTime: null,
          latestBoardingTime: null,
          maxFareAmountVnd: null,
          vehicleType: null,
        },
        understoodCriteria: null,
        missingFields: [],
        invalidFields: [],
        trips: [
          {
            tripId: trip.tripId,
            routeName: trip.route.name,
            fromStopId: stops[0].id,
            fromStopName: stops[0].name,
            toStopId: stops[1].id,
            toStopName: stops[1].name,
            boardingTime: trip.boardingTime,
            alightingTime: trip.alightingTime,
            vehicleType: trip.vehicleType,
            fareAmountVnd: trip.fareAmountVnd,
            bookingClosesAt: details.bookingClosesAt,
          },
        ],
        suggestedUseCase: 'UC-P05',
      })
    }
    if (url.pathname === `/api/v1/trips/${trip.tripId}`) {
      return response(details)
    }
    return response({}, 404)
  })
  vi.stubGlobal('fetch', fetcher)
})

afterEach(() => {
  csrfManager.clearToken()
  vi.useRealTimers()
  vi.unstubAllGlobals()
})

describe('Trợ lý AI menu hub integration (P11 + P12 -> P05)', () => {
  it('opens Trợ lý AI from menu, switches between Gợi ý chuyến and Hỗ trợ khách hàng, and opens exact P05 trip details', async () => {
    render(<App />)

    // 1. Open Trợ lý AI from main navigation menu
    fireEvent.click(screen.getByRole('button', { name: 'Trợ lý AI' }))

    // 2. Verify both tabs are accessible: switch to Hỗ trợ khách hàng (UC-P12) and back to Gợi ý chuyến (UC-P11)
    const supportTab = screen.getByRole('tab', { name: 'Hỗ trợ khách hàng (UC-P12)' })
    const suggestionTab = screen.getByRole('tab', { name: 'Gợi ý chuyến (UC-P11)' })

    fireEvent.click(supportTab)
    expect(screen.getByRole('heading', { name: /Hỏi đáp chính sách/ })).toBeTruthy()

    fireEvent.click(suggestionTab)
    expect(screen.getByLabelText(/Mô tả hành trình/i)).toBeTruthy()

    // 3. Submit a P11 query and click Xem chi tiết on the recommended trip
    fireEvent.change(screen.getByLabelText(/Mô tả hành trình/i), {
      target: { value: 'Tìm chuyến từ Demo Stop A đến Demo Stop B ngày 20/11/2026' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Gợi ý chuyến' }))

    const detailButton = await screen.findByRole('button', { name: /Xem chi tiết/ })
    fireEvent.click(detailButton)

    // 4. Verify P05 Trip Details opened for exact suggested tripId + fromStopId + toStopId
    await screen.findByRole('heading', { name: 'Các điểm dừng theo thứ tự' })
    const detailCall = fetcher.mock.calls
      .map(call => String(call[0]))
      .find(url => url.includes(`/api/v1/trips/${trip.tripId}?`))

    expect(detailCall).toBeTruthy()
    expect(detailCall).toContain(`fromStopId=${stops[0].id}`)
    expect(detailCall).toContain(`toStopId=${stops[1].id}`)
  })
})
