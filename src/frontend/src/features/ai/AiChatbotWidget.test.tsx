import { act, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { csrfManager } from '../../shared/api/httpClient'
import { NavigationProvider } from '../../shared/navigation/NavigationProvider'
import { SessionProvider } from '../../shared/session/SessionProvider'
import { emitSessionLifecycle } from '../../shared/session/sessionEvents'
import { details, response, stops, trip } from '../../test/journeyFixtures'
import { AiChatbotWidget } from './AiChatbotWidget'

const fetcher = vi.fn()

function renderWidget(onSelectTrip = vi.fn(), onOpenManualSearch = vi.fn()) {
  return render(
    <SessionProvider>
      <NavigationProvider>
        <AiChatbotWidget
          onSelectTrip={onSelectTrip}
          onOpenManualSearch={onOpenManualSearch}
          currentRoute="home"
        />
      </NavigationProvider>
    </SessionProvider>,
  )
}

beforeEach(() => {
  csrfManager.clearToken()
  window.location.hash = '#home'
  fetcher.mockReset().mockImplementation(async (input: string) => {
    const url = new URL(input, 'http://localhost')
    if (url.pathname === '/api/v1/auth/session') {
      return response({ code: 'UNAUTHENTICATED', message: 'No session', fieldErrors: [] }, 401)
    }
    if (url.pathname === '/api/session/csrf') {
      return response({ headerName: 'X-CSRF-TOKEN', token: 'csrf-chat-1' })
    }
    if (url.pathname === '/api/v1/ai/trip-recommendations') {
      return response({
        requestId: 'req-chat-p11',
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
          maxFareAmountVnd: 350000,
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
    if (url.pathname === '/api/v1/ai/support') {
      return response({
        requestId: 'req-chat-p12',
        status: 'Success',
        sourceType: 'FAQ_APPROVED',
        sourceRef: 'faq-pa5-v1.0#seat_hold',
        topic: 'seat_hold',
        topicLabel: 'Giữ ghế tạm thời',
        answer: 'Ghế được giữ tối đa 10 phút và tải lại trang không gia hạn.',
      })
    }
    return response({}, 404)
  })
  vi.stubGlobal('fetch', fetcher)
})

afterEach(() => {
  csrfManager.clearToken()
  vi.unstubAllGlobals()
})

describe('AiChatbotWidget (Messenger-style floating AI assistant)', () => {
  it('opens chat dialog, inserts emoji via icon picker, and sends via transport bus button', async () => {
    renderWidget()

    fireEvent.click(screen.getByRole('button', { name: 'Mở Trợ lý AI' }))
    expect(screen.getByRole('dialog', { name: 'Hộp thoại Trợ lý AI BusTrip' })).toBeTruthy()

    const input = screen.getByLabelText('Nhập tin nhắn gợi ý chuyến xe') as HTMLTextAreaElement
    fireEvent.change(input, { target: { value: 'Tìm xe đi Đà Lạt ngày mai ' } })

    // Open emoji picker and pick the bus emoji
    fireEvent.click(screen.getByRole('button', { name: 'Chọn biểu tượng cảm xúc' }))
    expect(screen.getByRole('dialog', { name: 'Chọn biểu tượng cảm xúc' })).toBeTruthy()
    fireEvent.click(screen.getByRole('button', { name: 'Chèn biểu tượng Xe khách' }))

    expect(input.value).toBe('Tìm xe đi Đà Lạt ngày mai 🚌')

    // Send button contains transport bus SVG icon and triggers API call
    const sendBtn = screen.getByRole('button', { name: 'Gửi tin nhắn' })
    expect(sendBtn.querySelector('.ai-send-bus-svg')).toBeTruthy()
    fireEvent.click(sendBtn)

    await screen.findByText('Tìm thấy 1 chuyến phù hợp.')
    expect(screen.getByText('Tìm xe đi Đà Lạt ngày mai 🚌')).toBeTruthy()
    expect(screen.getByText(trip.route.name)).toBeTruthy()
  })

  it('sends quick-reply suggestion immediately in both P11 and P12 modes', async () => {
    renderWidget()

    fireEvent.click(screen.getByRole('button', { name: 'Mở Trợ lý AI' }))

    // Click a P11 quick suggestion
    fireEvent.click(screen.getByRole('button', { name: 'Miền Đông → Đà Lạt ngày mai' }))
    await screen.findByText('Tìm thấy 1 chuyến phù hợp.')

    // Switch to P12 support and click a quick FAQ suggestion
    fireEvent.click(screen.getByRole('tab', { name: 'Hỗ trợ khách hàng' }))
    fireEvent.click(screen.getByRole('button', { name: 'Thời gian giữ ghế?' }))

    await screen.findByText('Ghế được giữ tối đa 10 phút và tải lại trang không gia hạn.')
    expect(screen.getByText('Giữ ghế tạm thời')).toBeTruthy()
  })

  it('displays fallback message with retry-after on 429 rate limit', async () => {
    const base = fetcher.getMockImplementation()!
    fetcher.mockImplementation(async (input: string) => {
      if (input.includes('/api/v1/ai/trip-recommendations')) {
        return new Response(
          JSON.stringify({
            code: 'AI_LIMIT_REACHED',
            message: 'Trợ lý AI đã chạm giới hạn yêu cầu.',
            fieldErrors: [],
            requestId: 'req-429',
            status: 'Fallback',
            reason: 'LIMIT_REACHED',
            suggestedUseCase: 'UC-P04',
            retryAfterSeconds: 25,
          }),
          {
            status: 429,
            headers: {
              'Content-Type': 'application/json',
              'Retry-After': '25',
            },
          },
        )
      }
      return base(input)
    })

    renderWidget()
    fireEvent.click(screen.getByRole('button', { name: 'Mở Trợ lý AI' }))
    fireEvent.click(screen.getByRole('button', { name: 'Miền Đông → Đà Lạt ngày mai' }))

    await screen.findByText('Đã chạm giới hạn yêu cầu AI')
    expect(screen.getByText(/25 giây/)).toBeTruthy()
  })

  it('clears private owned booking facts bubble when session logs out', async () => {
    const base = fetcher.getMockImplementation()!
    fetcher.mockImplementation(async (input: string) => {
      if (input.includes('/api/v1/auth/session')) {
        return response({
          accountId: 'passenger-1',
          fullName: 'Nguyễn Văn A',
          role: 'PASSENGER',
        })
      }
      if (input.includes('/api/v1/ai/support')) {
        return response({
          requestId: 'req-bk-1',
          status: 'Success',
          sourceType: 'BOOKING_QUERY_PORT',
          sourceRef: 'BK-2026-0001',
          answer: 'Đây là trạng thái hiện tại của đặt chỗ BK-2026-0001.',
          bookingFacts: {
            bookingReference: 'BK-2026-0001',
            routeName: 'Sài Gòn – Đà Lạt',
            fromStopName: 'Bến xe Miền Đông',
            toStopName: 'Bến xe Đà Lạt',
            boardingTime: '2026-11-20T01:00:00Z',
            alightingTime: '2026-11-20T07:30:00Z',
            bookingStatus: 'Confirmed',
            paymentStatus: 'Succeeded',
            refundStatuses: [],
            reconciliationStatuses: [],
            seats: [{ seatLabel: 'A1', ticketStatus: 'Valid' }],
          },
        })
      }
      return base(input)
    })

    renderWidget()
    fireEvent.click(screen.getByRole('button', { name: 'Mở Trợ lý AI' }))
    fireEvent.click(screen.getByRole('tab', { name: 'Hỗ trợ khách hàng' }))
    fireEvent.click(screen.getByRole('button', { name: /Đính kèm mã đặt chỗ/ }))
    fireEvent.change(screen.getByLabelText('Mã đặt chỗ tùy chọn'), {
      target: { value: 'BK-2026-0001' },
    })
    fireEvent.change(screen.getByLabelText('Nhập tin nhắn hỗ trợ khách hàng'), {
      target: { value: 'Kiểm tra trạng thái đơn của tôi' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Gửi tin nhắn' }))

    await screen.findByText('Mã đơn: BK-2026-0001')

    // Emit logout lifecycle event and confirm private booking facts bubble is purged
    act(() => {
      emitSessionLifecycle({ type: 'logout' })
    })

    expect(screen.queryByText('Mã đơn: BK-2026-0001')).toBeNull()
  })

  it('forwards greetings to the backend AI for dynamic natural replies', async () => {
    const base = fetcher.getMockImplementation()!
    fetcher.mockImplementation(async (input: string) => {
      if (input.includes('/api/v1/ai/support')) {
        return response({
          requestId: 'req-smalltalk-1',
          status: 'Success',
          sourceType: 'AI_CONVERSATION',
          sourceRef: 'small-talk',
          answer: 'Chào bạn nha! Hôm nay mình có thể hỗ trợ bạn chuyện gì về BusTrip đây?',
        })
      }
      return base(input)
    })

    renderWidget()
    fireEvent.click(screen.getByRole('button', { name: 'Mở Trợ lý AI' }))
    fireEvent.click(screen.getByRole('tab', { name: 'Hỗ trợ khách hàng' }))

    const input = screen.getByLabelText('Nhập tin nhắn hỗ trợ khách hàng')
    fireEvent.change(input, { target: { value: 'hello' } })
    fireEvent.click(screen.getByRole('button', { name: 'Gửi tin nhắn' }))

    await screen.findByText('Chào bạn nha! Hôm nay mình có thể hỗ trợ bạn chuyện gì về BusTrip đây?')
  })

  it('keeps Gợi ý chuyến and Hỗ trợ khách hàng conversations completely separate', async () => {
    renderWidget()
    fireEvent.click(screen.getByRole('button', { name: 'Mở Trợ lý AI' }))

    // Send a trip query in Gợi ý chuyến tab
    fireEvent.click(screen.getByRole('button', { name: 'Miền Đông → Đà Lạt ngày mai' }))
    await screen.findByText('Tìm thấy 1 chuyến phù hợp.')

    // Switch to Hỗ trợ khách hàng tab — trip messages must NOT appear here
    fireEvent.click(screen.getByRole('tab', { name: 'Hỗ trợ khách hàng' }))
    expect(screen.queryByText('Tìm thấy 1 chuyến phù hợp.')).toBeNull()

    // Send a FAQ question in Hỗ trợ khách hàng tab
    fireEvent.click(screen.getByRole('button', { name: 'Thời gian giữ ghế?' }))
    await screen.findByText('Ghế được giữ tối đa 10 phút và tải lại trang không gia hạn.')

    // Reset only the active Hỗ trợ khách hàng thread — Gợi ý chuyến history stays intact
    fireEvent.click(screen.getByRole('button', { name: 'Làm mới cuộc trò chuyện' }))
    expect(screen.queryByText('Ghế được giữ tối đa 10 phút và tải lại trang không gia hạn.')).toBeNull()

    fireEvent.click(screen.getByRole('tab', { name: 'Gợi ý chuyến' }))
    expect(screen.getByText('Tìm thấy 1 chuyến phù hợp.')).toBeTruthy()
  })

  it('sends multi-turn conversation history in Gợi ý chuyến and Hỗ trợ khách hàng while excluding booking refs', async () => {
    const tripBodies: Array<Record<string, unknown>> = []
    const supportBodies: Array<Record<string, unknown>> = []
    const base = fetcher.getMockImplementation()!
    fetcher.mockImplementation(async (input: string, init?: RequestInit) => {
      if (input.includes('/api/v1/ai/trip-recommendations')) {
        const parsed = JSON.parse(String(init?.body ?? '{}')) as Record<string, unknown>
        tripBodies.push(parsed)
        if (tripBodies.length === 1) {
          return response({
            requestId: 'req-p11-turn-1',
            status: 'Clarification',
            sourceType: 'TRIP_CRITERIA_VALIDATOR',
            sourceRef: 'UC-P11',
            message: 'Bạn muốn đi vào ngày nào?',
            reason: 'INVALID_CRITERIA',
            appliedCriteria: null,
            understoodCriteria: {
              fromStopName: 'TP.HCM',
              toStopName: 'Đà Nẵng',
              boardingDate: null,
              earliestBoardingTime: null,
              latestBoardingTime: null,
              maxFareAmountVnd: null,
              vehicleType: null,
            },
            missingFields: ['boardingDate'],
            invalidFields: [],
            trips: [],
            suggestedUseCase: 'UC-P04',
          })
        }
        return base(input, init)
      }
      if (input.includes('/api/v1/ai/support')) {
        const parsed = JSON.parse(String(init?.body ?? '{}')) as Record<string, unknown>
        supportBodies.push(parsed)
        return response({
          requestId: `req-p12-turn-${supportBodies.length}`,
          status: 'Success',
          sourceType: 'FAQ_APPROVED',
          sourceRef: 'cancellation_refund:faq-pa5-v1.0',
          topic: 'cancellation_refund',
          topicLabel: 'Hủy vé & hoàn tiền',
          answer: supportBodies.length === 1
            ? 'Khách tự hủy trước 12 giờ được hoàn 90%.'
            : 'Nhà xe hủy chuyến được hoàn 100%.',
        })
      }
      return base(input, init)
    })

    renderWidget()
    fireEvent.click(screen.getByRole('button', { name: 'Mở Trợ lý AI' }))

    // P11 Turn 1
    const tripInput = screen.getByLabelText('Nhập tin nhắn gợi ý chuyến xe')
    fireEvent.change(tripInput, { target: { value: 'Mình muốn đi TP.HCM tới Đà Nẵng' } })
    fireEvent.click(screen.getByRole('button', { name: 'Gửi tin nhắn' }))
    await screen.findByText('Bạn muốn đi vào ngày nào?')
    expect(tripBodies[0].history).toBeUndefined()

    // P11 Turn 2 sends Turn 1 context including extracted criteria
    fireEvent.change(tripInput, { target: { value: 'thời gian đi là ngày mai' } })
    fireEvent.click(screen.getByRole('button', { name: 'Gửi tin nhắn' }))
    await screen.findByText('Tìm thấy 1 chuyến phù hợp.')
    const sentTripHistory = tripBodies[1].history as Array<{ role: string; text: string }>
    expect(sentTripHistory).toHaveLength(2)
    expect(sentTripHistory[0]).toEqual({ role: 'user', text: 'Mình muốn đi TP.HCM tới Đà Nẵng' })
    expect(sentTripHistory[1].role).toBe('assistant')
    expect(sentTripHistory[1].text).toContain('TP.HCM')
    expect(sentTripHistory[1].text).toContain('Đà Nẵng')

    // P12 Turn 1 & Turn 2 link context
    fireEvent.click(screen.getByRole('tab', { name: 'Hỗ trợ khách hàng' }))
    const supportInput = screen.getByLabelText('Nhập tin nhắn hỗ trợ khách hàng')
    fireEvent.change(supportInput, { target: { value: 'Hủy vé hoàn bao nhiêu?' } })
    fireEvent.click(screen.getByRole('button', { name: 'Gửi tin nhắn' }))
    await screen.findByText('Khách tự hủy trước 12 giờ được hoàn 90%.')

    fireEvent.change(supportInput, { target: { value: 'Vậy nhà xe tự hủy thì sao?' } })
    fireEvent.click(screen.getByRole('button', { name: 'Gửi tin nhắn' }))
    await screen.findByText('Nhà xe hủy chuyến được hoàn 100%.')

    const sentSupportHistory = supportBodies[1].history as Array<{ role: string; text: string }>
    expect(sentSupportHistory).toHaveLength(2)
    expect(sentSupportHistory[0]).toEqual({ role: 'user', text: 'Hủy vé hoàn bao nhiêu?' })
    expect(sentSupportHistory[1]).toEqual({ role: 'assistant', text: 'Khách tự hủy trước 12 giờ được hoàn 90%.' })
  })
})
