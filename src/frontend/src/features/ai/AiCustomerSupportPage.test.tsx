import { act, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { AiCustomerSupportPage } from './AiCustomerSupportPage'
import { csrfManager } from '../../shared/api/httpClient'
import { NavigationProvider } from '../../shared/navigation/NavigationProvider'
import { useNavigation } from '../../shared/navigation/navigationContext'
import { SessionProvider } from '../../shared/session/SessionProvider'
import { emitSessionLifecycle } from '../../shared/session/sessionEvents'
import type { SessionUser } from '../../shared/session/sessionTypes'

const fetcher = vi.fn()

function jsonResponse(body: unknown, status = 200, headers: Record<string, string> = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json', ...headers },
  })
}

function RouteInspector() {
  const nav = useNavigation()
  return (
    <div data-testid="route-inspector">
      {nav.route}|{nav.returnTo ?? 'none'}
    </div>
  )
}

function renderSupportPage(initialUser: SessionUser | null = null) {
  window.location.hash = '#assistant'
  return render(
    <SessionProvider initialUser={initialUser} skipInitialRestore>
      <NavigationProvider>
        <RouteInspector />
        <AiCustomerSupportPage />
      </NavigationProvider>
    </SessionProvider>,
  )
}

beforeEach(() => {
  csrfManager.clearToken()
  fetcher.mockReset()
  vi.stubGlobal('fetch', fetcher)
})

afterEach(() => {
  csrfManager.clearToken()
  vi.unstubAllGlobals()
})

describe('AiCustomerSupportPage (UC-P12)', () => {
  it('answers a public Vietnamese FAQ question via quick topic button', async () => {
    fetcher.mockImplementation(async (input: string) => {
      if (input === '/api/session/csrf') {
        return jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'csrf-1' })
      }
      if (input === '/api/v1/ai/support') {
        return jsonResponse({
          requestId: 'req-faq-1',
          status: 'Success',
          sourceType: 'FAQ_APPROVED',
          sourceRef: 'cancellation_refund:faq-pa5-v1.0 (UC-P10)',
          topic: 'cancellation_refund',
          topicLabel: 'Hủy vé & hoàn tiền',
          answer: 'Đặt chỗ đã xác nhận hủy trước ít nhất 12 giờ và chưa check-in được hoàn 90%.',
        })
      }
      return jsonResponse({}, 404)
    })

    renderSupportPage(null)

    fireEvent.click(screen.getByRole('button', { name: 'Hủy vé & hoàn tiền' }))

    expect(
      await screen.findByText(/Đặt chỗ đã xác nhận hủy trước ít nhất 12 giờ và chưa check-in được hoàn 90%/),
    ).toBeTruthy()
    expect(screen.getByText(/cancellation_refund:faq-pa5-v1.0/)).toBeTruthy()
  })

  it('renders natural AI conversation greetings without exposing technical small-talk sourceRef', async () => {
    fetcher.mockImplementation(async (input: string) => {
      if (input === '/api/session/csrf') {
        return jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'csrf-greeting' })
      }
      if (input === '/api/v1/ai/support') {
        return jsonResponse({
          requestId: 'req-greeting-1',
          status: 'Success',
          sourceType: 'AI_CONVERSATION',
          sourceRef: 'small-talk',
          topic: null,
          topicLabel: null,
          answer: 'Chào bạn nha! Mình có thể giúp gì cho bạn về BusTrip hôm nay?',
        })
      }
      return jsonResponse({}, 404)
    })

    renderSupportPage(null)

    fireEvent.change(screen.getByLabelText(/Câu hỏi của bạn/), {
      target: { value: 'hello' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Gửi câu hỏi' }))

    expect(
      await screen.findByText(/Chào bạn nha! Mình có thể giúp gì cho bạn về BusTrip hôm nay\?/),
    ).toBeTruthy()
    expect(screen.getByText('Trợ lý AI · Hội thoại tự nhiên')).toBeTruthy()
    expect(screen.queryByText(/Nguồn: small-talk/)).toBeNull()
  })

  it('prompts UC-P02 login on 401 LOGIN_REQUIRED and preserves returnTo=ai-assistant', async () => {
    fetcher.mockImplementation(async (input: string) => {
      if (input === '/api/session/csrf') {
        return jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'csrf-2' })
      }
      if (input === '/api/v1/ai/support') {
        return jsonResponse(
          {
            code: 'AI_LOGIN_REQUIRED',
            message: 'Bạn cần đăng nhập tài khoản Hành khách (UC-P02) để xem đặt chỗ cá nhân.',
            fieldErrors: [],
            requestId: 'req-a4',
            status: 'Fallback',
            reason: 'LOGIN_REQUIRED',
            suggestedUseCase: 'UC-P02',
          },
          401,
        )
      }
      return jsonResponse({}, 404)
    })

    renderSupportPage(null)

    fireEvent.change(screen.getByLabelText(/Câu hỏi của bạn/), {
      target: { value: 'Kiểm tra đặt chỗ của tôi' },
    })
    fireEvent.change(screen.getByLabelText(/Mã đặt chỗ Booking/), {
      target: { value: 'BK-2026-0001' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Gửi câu hỏi' }))

    const alert = await screen.findByRole('alert')
    expect(alert.textContent).toContain('Cần đăng nhập để xem đặt chỗ cá nhân')
    fireEvent.click(screen.getByRole('button', { name: 'Đăng nhập ngay (UC-P02)' }))
    expect(screen.getByTestId('route-inspector').textContent).toBe('login|ai-assistant')
  })

  it('renders owned Booking facts separately for Booking, Payment, Ticket, Refund, and Reconciliation', async () => {
    fetcher.mockImplementation(async (input: string) => {
      if (input === '/api/session/csrf') {
        return jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'csrf-3' })
      }
      if (input === '/api/v1/ai/support') {
        return jsonResponse({
          requestId: 'req-a9',
          status: 'Success',
          sourceType: 'BOOKING_QUERY_PORT',
          sourceRef: 'BK-2026-0001',
          topic: 'booking_status',
          topicLabel: 'Thông tin đặt chỗ của bạn',
          answer: 'Thông tin đặt chỗ BK-2026-0001 đã xác minh quyền sở hữu.',
          suggestedUseCase: 'UC-P06',
          bookingFacts: {
            bookingReference: 'BK-2026-0001',
            routeName: 'TP.HCM - Đà Lạt',
            fromStopName: 'Bến xe Miền Đông',
            toStopName: 'Bến xe Đà Lạt',
            boardingTime: '2026-12-15T08:00:00+07:00',
            alightingTime: '2026-12-15T14:00:00+07:00',
            bookingStatus: 'Confirmed',
            paymentStatus: 'Succeeded',
            refundStatuses: ['NotRequired'],
            reconciliationStatuses: ['NotRequired'],
            seats: [
              { seatLabel: 'A1', ticketStatus: 'Valid' },
              { seatLabel: 'A2', ticketStatus: 'CheckedIn' },
            ],
          },
        })
      }
      return jsonResponse({}, 404)
    })

    renderSupportPage({
      accountId: 'a1111111-1111-4111-8111-111111111111',
      fullName: 'Hành khách A',
      role: 'PASSENGER',
    })

    fireEvent.change(screen.getByLabelText(/Câu hỏi của bạn/), {
      target: { value: 'Xem trạng thái đặt chỗ' },
    })
    fireEvent.change(screen.getByLabelText(/Mã đặt chỗ Booking/), {
      target: { value: 'BK-2026-0001' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Gửi câu hỏi' }))

    expect(await screen.findByLabelText('Thông tin đặt chỗ của bạn')).toBeTruthy()
    expect(screen.getByText('Confirmed')).toBeTruthy()
    expect(screen.getByText('Succeeded')).toBeTruthy()
    expect(screen.getByText(/A1/)).toBeTruthy()
    expect(screen.getByText(/CheckedIn/)).toBeTruthy()
  })

  it('renders unpaid Pending booking with null paymentStatus and null ticketStatus', async () => {
    fetcher.mockImplementation(async (input: string) => {
      if (input === '/api/session/csrf') {
        return jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'csrf-pending' })
      }
      if (input === '/api/v1/ai/support') {
        return jsonResponse({
          requestId: 'req-a9-pending',
          status: 'Success',
          sourceType: 'BOOKING_QUERY_PORT',
          sourceRef: 'BK-2026-PENDING',
          topic: 'booking_status',
          topicLabel: 'Thông tin đặt chỗ của bạn',
          answer: 'Thông tin đặt chỗ BK-2026-PENDING (Pending).',
          suggestedUseCase: 'UC-P06',
          bookingFacts: {
            bookingReference: 'BK-2026-PENDING',
            routeName: 'TP.HCM - Đà Lạt',
            fromStopName: 'Bến xe Miền Đông',
            toStopName: 'Bến xe Đà Lạt',
            boardingTime: '2026-12-15T08:00:00+07:00',
            alightingTime: '2026-12-15T14:00:00+07:00',
            bookingStatus: 'Pending',
            paymentStatus: null,
            refundStatuses: [],
            reconciliationStatuses: [],
            seats: [{ seatLabel: 'B1', ticketStatus: null }],
          },
        })
      }
      return jsonResponse({}, 404)
    })

    renderSupportPage({
      accountId: 'a1111111-1111-4111-8111-111111111111',
      fullName: 'Hành khách A',
      role: 'PASSENGER',
    })

    fireEvent.change(screen.getByLabelText(/Câu hỏi của bạn/), {
      target: { value: 'Kiểm tra đơn chưa thanh toán' },
    })
    fireEvent.change(screen.getByLabelText(/Mã đặt chỗ Booking/), {
      target: { value: 'BK-2026-PENDING' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Gửi câu hỏi' }))

    expect(await screen.findByLabelText('Thông tin đặt chỗ của bạn')).toBeTruthy()
    expect(screen.getByText('Pending')).toBeTruthy()
    expect(screen.getByText('Chưa có giao dịch')).toBeTruthy()
    expect(screen.getByText(/Chưa phát hành vé/)).toBeTruthy()
  })

  it('clears displayed personal Booking facts when session expires', async () => {
    fetcher.mockImplementation(async (input: string) => {
      if (input === '/api/session/csrf') {
        return jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'csrf-exp' })
      }
      if (input === '/api/v1/ai/support') {
        return jsonResponse({
          requestId: 'req-a9-exp',
          status: 'Success',
          sourceType: 'BOOKING_QUERY_PORT',
          sourceRef: 'BK-2026-0001',
          topic: 'booking_status',
          topicLabel: 'Thông tin đặt chỗ của bạn',
          answer: 'Thông tin đặt chỗ BK-2026-0001.',
          suggestedUseCase: 'UC-P06',
          bookingFacts: {
            bookingReference: 'BK-2026-0001',
            routeName: 'TP.HCM - Đà Lạt',
            fromStopName: 'Bến xe Miền Đông',
            toStopName: 'Bến xe Đà Lạt',
            boardingTime: '2026-12-15T08:00:00+07:00',
            alightingTime: '2026-12-15T14:00:00+07:00',
            bookingStatus: 'Confirmed',
            paymentStatus: 'Succeeded',
            refundStatuses: ['NotRequired'],
            reconciliationStatuses: ['NotRequired'],
            seats: [{ seatLabel: 'A1', ticketStatus: 'Valid' }],
          },
        })
      }
      return jsonResponse({}, 404)
    })

    renderSupportPage({
      accountId: 'a1111111-1111-4111-8111-111111111111',
      fullName: 'Hành khách A',
      role: 'PASSENGER',
    })

    fireEvent.change(screen.getByLabelText(/Câu hỏi của bạn/), {
      target: { value: 'Xem trạng thái đặt chỗ BK-2026-0001' },
    })
    fireEvent.change(screen.getByLabelText(/Mã đặt chỗ Booking/), {
      target: { value: 'BK-2026-0001' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Gửi câu hỏi' }))

    expect(await screen.findByLabelText('Thông tin đặt chỗ của bạn')).toBeTruthy()

    act(() => {
      emitSessionLifecycle({ type: 'expired' })
    })

    expect(screen.queryByLabelText('Thông tin đặt chỗ của bạn')).toBeNull()
    expect(screen.queryByText('BK-2026-0001')).toBeNull()
    expect(screen.getByLabelText<HTMLTextAreaElement>(/Câu hỏi của bạn/).value).toBe('')
    expect(screen.getByLabelText<HTMLInputElement>(/Mã đặt chỗ Booking/).value).toBe('')
  })

  it('aborts in-flight Booking request and ignores late response after session change', async () => {
    let resolveSupport: ((value: Response) => void) | undefined
    let capturedSignal: AbortSignal | undefined

    fetcher.mockImplementation((input: string, init?: RequestInit) => {
      if (input === '/api/session/csrf') {
        return Promise.resolve(jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'csrf-late' }))
      }
      if (input === '/api/v1/ai/support') {
        capturedSignal = init?.signal ?? undefined
        return new Promise<Response>(resolve => {
          resolveSupport = resolve
        })
      }
      return Promise.resolve(jsonResponse({}, 404))
    })

    renderSupportPage({
      accountId: 'a1111111-1111-4111-8111-111111111111',
      fullName: 'Hành khách A',
      role: 'PASSENGER',
    })

    fireEvent.change(screen.getByLabelText(/Câu hỏi của bạn/), {
      target: { value: 'Xem trạng thái đặt chỗ' },
    })
    fireEvent.change(screen.getByLabelText(/Mã đặt chỗ Booking/), {
      target: { value: 'BK-2026-LATE' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Gửi câu hỏi' }))

    await screen.findByText(/Đang kiểm tra dữ liệu/)

    act(() => {
      emitSessionLifecycle({ type: 'logout' })
    })

    expect(capturedSignal?.aborted).toBe(true)

    await act(async () => {
      resolveSupport?.(
        jsonResponse({
          requestId: 'req-a9-late',
          status: 'Success',
          sourceType: 'BOOKING_QUERY_PORT',
          sourceRef: 'BK-2026-LATE',
          topic: 'booking_status',
          topicLabel: 'Thông tin đặt chỗ của bạn',
          answer: 'Thông tin đặt chỗ BK-2026-LATE.',
          bookingFacts: {
            bookingReference: 'BK-2026-LATE',
            routeName: 'TP.HCM - Đà Lạt',
            fromStopName: 'Bến xe Miền Đông',
            toStopName: 'Bến xe Đà Lạt',
            boardingTime: '2026-12-15T08:00:00+07:00',
            alightingTime: '2026-12-15T14:00:00+07:00',
            bookingStatus: 'Confirmed',
            paymentStatus: 'Succeeded',
            refundStatuses: ['NotRequired'],
            reconciliationStatuses: ['NotRequired'],
            seats: [{ seatLabel: 'A1', ticketStatus: 'Valid' }],
          },
        }),
      )
    })

    expect(screen.queryByLabelText('Thông tin đặt chỗ của bạn')).toBeNull()
    expect(screen.queryByText(/BK-2026-LATE/)).toBeNull()
  })

  it('shows blocked message for another user booking (404 A5) and rate limit retryAfter (429 A3)', async () => {
    let call = 0
    fetcher.mockImplementation(async (input: string) => {
      if (input === '/api/session/csrf') {
        return jsonResponse({ headerName: 'X-CSRF-TOKEN', token: 'csrf-4' })
      }
      if (input === '/api/v1/ai/support') {
        call += 1
        if (call === 1) {
          return jsonResponse(
            {
              code: 'AI_BOOKING_INACCESSIBLE',
              message: 'Không tìm thấy đặt chỗ thuộc quyền truy cập của tài khoản hiện tại.',
              fieldErrors: [],
              requestId: 'req-a5',
              status: 'Fallback',
              reason: 'BOOKING_INACCESSIBLE',
              suggestedUseCase: 'UC-P06',
            },
            404,
          )
        }
        return jsonResponse(
          {
            code: 'AI_LIMIT_REACHED',
            message: 'Bạn đã gửi quá số lượt yêu cầu cho phép trong 1 phút.',
            fieldErrors: [],
            requestId: 'req-429',
            status: 'Fallback',
            reason: 'LIMIT_REACHED',
            suggestedUseCase: 'UC-P04',
            retryAfterSeconds: 45,
          },
          429,
          { 'Retry-After': '45' },
        )
      }
      return jsonResponse({}, 404)
    })

    renderSupportPage({
      accountId: 'b2222222-2222-4222-8222-222222222222',
      fullName: 'Hành khách B',
      role: 'PASSENGER',
    })

    fireEvent.change(screen.getByLabelText(/Câu hỏi của bạn/), {
      target: { value: 'Xem đặt chỗ của người khác' },
    })
    fireEvent.change(screen.getByLabelText(/Mã đặt chỗ Booking/), {
      target: { value: 'BK-OTHER' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Gửi câu hỏi' }))

    const alertA5 = await screen.findByRole('alert')
    expect(alertA5.textContent).toContain('Không tìm thấy đặt chỗ thuộc quyền truy cập')

    fireEvent.click(screen.getByRole('button', { name: 'Gửi câu hỏi' }))
    const alert429 = await screen.findByRole('alert')
    expect(alert429.textContent).toContain('45 giây')
  })
})
