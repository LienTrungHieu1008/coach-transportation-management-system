import { fireEvent, render, screen, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import App from '../../App'
import { csrfManager } from '../../shared/api/httpClient'
import { details, response, stops, trip } from '../../test/journeyFixtures'

const fetcher = vi.fn()

function jsonResponse(body: unknown, status = 200, headers?: Record<string, string>) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json', ...headers },
  })
}

beforeEach(() => {
  window.location.hash = ''
  csrfManager.clearToken()
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date(details.serverTime))
  fetcher.mockReset().mockImplementation(async (input: string) => {
    const url = new URL(input, 'http://localhost')
    if (url.pathname === '/api/v1/auth/session') {
      return jsonResponse({ code: 'UNAUTHENTICATED', message: 'No session', fieldErrors: [] }, 401)
    }
    if (url.pathname === '/api/session/csrf') {
      return jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'csrf-token-1' })
    }
    if (url.pathname === '/api/v1/stops') {
      return response({ items: stops, serverTime: details.serverTime })
    }
    if (url.pathname === `/api/v1/trips/${trip.tripId}`) {
      return response(details)
    }
    if (url.pathname === '/api/v1/ai/trip-recommendations') {
      return jsonResponse({
        requestId: 'req-p11-1',
        status: 'Success',
        sourceType: 'TRIP_QUERY_PORT',
        sourceRef: 'UC-P11',
        message: 'Tìm thấy 1 chuyến xe hiện hành phù hợp với tiêu chí của bạn.',
        reason: null,
        appliedCriteria: {
          fromStopId: stops[0].id,
          fromStopName: stops[0].name,
          toStopId: stops[1].id,
          toStopName: stops[1].name,
          boardingDate: '2026-11-20',
          earliestBoardingTime: '06:00',
          latestBoardingTime: '12:00',
          maxFareAmountVnd: 200000,
          vehicleType: 'Demo coach',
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
            bookingClosesAt: trip.bookingClosesAt,
          },
        ],
        suggestedUseCase: null,
      })
    }
    return response(details)
  })
  vi.stubGlobal('fetch', fetcher)
})

afterEach(() => {
  vi.useRealTimers()
  csrfManager.clearToken()
})

async function openAssistant() {
  render(<App />)
  fireEvent.click(screen.getByRole('button', { name: 'Trợ lý AI' }))
  await screen.findByRole('heading', { name: /Gợi ý chuyến xe bằng ngôn ngữ tự nhiên/ })
}

describe('UC-P11 AI Trip Assistant UI', () => {
  it('recommends real trips and opens P05 trip details on selection', async () => {
    await openAssistant()
    fireEvent.change(screen.getByLabelText(/Mô tả hành trình/), {
      target: { value: 'Tìm xe từ Demo Stop A đi Demo Stop B ngày 20/11/2026 buổi sáng dưới 200k' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Gợi ý chuyến' }))

    await screen.findByText(/Tìm thấy 1 chuyến xe hiện hành/)
    expect(screen.getByText(trip.route.name)).toBeTruthy()
    expect(screen.getByText('100.000đ')).toBeTruthy()

    fireEvent.click(screen.getByRole('button', { name: /Xem chi tiết/ }))
    await screen.findByRole('heading', { name: 'Các điểm dừng theo thứ tự' })
    expect(
      fetcher.mock.calls.some(call =>
        String(call[0]).includes(`/trips/${trip.tripId}?fromStopId=${stops[0].id}&toStopId=${stops[1].id}`),
      ),
    ).toBe(true)
  })

  it('shows clarification and understood criteria when required information is missing', async () => {
    const base = fetcher.getMockImplementation()!
    fetcher.mockImplementation(async (input: string) => {
      if (String(input).includes('/ai/trip-recommendations')) {
        return jsonResponse({
          requestId: 'req-p11-clarify',
          status: 'Clarification',
          sourceType: 'TRIP_CRITERIA_VALIDATOR',
          sourceRef: 'UC-P11',
          message: 'Vui lòng bổ sung thông tin bắt buộc còn thiếu: điểm trả, ngày lên xe.',
          reason: 'INVALID_CRITERIA',
          appliedCriteria: null,
          understoodCriteria: {
            fromStopName: 'Demo Stop A',
            toStopName: null,
            boardingDate: null,
            earliestBoardingTime: null,
            latestBoardingTime: null,
            maxFareAmountVnd: null,
            vehicleType: null,
          },
          missingFields: ['toStop', 'boardingDate'],
          invalidFields: [],
          trips: [],
          suggestedUseCase: 'UC-P04',
        })
      }
      return base(input)
    })

    await openAssistant()
    fireEvent.change(screen.getByLabelText(/Mô tả hành trình/), {
      target: { value: 'Tìm xe xuất phát từ Demo Stop A' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Gợi ý chuyến' }))

    await screen.findByRole('heading', { name: /Cần bổ sung hoặc điều chỉnh tiêu chí tìm chuyến/ })
    expect(screen.getByText(/điểm trả, ngày lên xe/)).toBeTruthy()
    expect(screen.getByText('Demo Stop A')).toBeTruthy()
  })

  it('shows fallback with UC-P04 action when AI provider times out or is unavailable', async () => {
    const base = fetcher.getMockImplementation()!
    fetcher.mockImplementation(async (input: string) => {
      if (String(input).includes('/ai/trip-recommendations')) {
        return jsonResponse(
          {
            code: 'AI_TIMEOUT',
            message: 'Trợ lý AI phản hồi quá thời gian cho phép (10 giây). Vui lòng thử lại hoặc dùng tìm chuyến thủ công.',
            fieldErrors: [],
            requestId: 'req-p11-timeout',
            status: 'Fallback',
            reason: 'TIMEOUT',
            suggestedUseCase: 'UC-P04',
          },
          503,
        )
      }
      return base(input)
    })

    await openAssistant()
    fireEvent.change(screen.getByLabelText(/Mô tả hành trình/), {
      target: { value: 'Tìm xe từ Demo Stop A đi Demo Stop B ngày 20/11/2026' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Gợi ý chuyến' }))

    const alert = await screen.findByRole('alert')
    expect(within(alert).getByRole('heading', { name: /quá thời gian/ })).toBeTruthy()
    fireEvent.click(within(alert).getByRole('button', { name: /Mở tìm chuyến thủ công/ }))
    await screen.findByLabelText('Điểm đón')
  })

  it('shows rate-limit fallback with retry-after seconds on HTTP 429', async () => {
    const base = fetcher.getMockImplementation()!
    fetcher.mockImplementation(async (input: string) => {
      if (String(input).includes('/ai/trip-recommendations')) {
        return jsonResponse(
          {
            code: 'AI_LIMIT_REACHED',
            message: 'Bạn đã gửi quá số lượt yêu cầu cho phép trong 1 phút.',
            fieldErrors: [],
            requestId: 'req-p11-429',
            status: 'Fallback',
            reason: 'LIMIT_REACHED',
            suggestedUseCase: 'UC-P04',
            retryAfterSeconds: 45,
          },
          429,
          { 'Retry-After': '45' },
        )
      }
      return base(input)
    })

    await openAssistant()
    fireEvent.change(screen.getByLabelText(/Mô tả hành trình/), {
      target: { value: 'Tìm xe từ Demo Stop A đi Demo Stop B ngày 20/11/2026' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Gợi ý chuyến' }))

    const alert = await screen.findByRole('alert')
    expect(within(alert).getByRole('heading', { name: /chạm giới hạn yêu cầu AI/ })).toBeTruthy()
    expect(alert.textContent).toContain('45 giây')
  })

  it('uses relative dates in example prompts instead of expired hardcoded dates', async () => {
    await openAssistant()
    expect(screen.queryByText(/20\/11\/2026/)).toBeNull()
    expect(screen.getAllByRole('button', { name: /ngày mai/ }).length).toBeGreaterThan(0)
  })
})
