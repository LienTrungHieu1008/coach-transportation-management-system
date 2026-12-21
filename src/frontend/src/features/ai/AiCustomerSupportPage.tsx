import { useEffect, useRef, useState, type FormEvent } from 'react'
import { askCustomerSupport } from '../../shared/api/aiSupport'
import {
  extractSupportFallbackPayload,
  type CustomerSupportResponse,
  type OwnedBookingFactsDto,
  type PublicTripFactsDto,
} from '../../shared/api/aiSupportTypes'
import { ApiClientError, isAbortError } from '../../shared/api/httpClient'
import { useNavigation } from '../../shared/navigation/navigationContext'
import { useSession } from '../../shared/session/sessionContext'
import { subscribeSessionLifecycle } from '../../shared/session/sessionEvents'
import type { AiConversationTurn } from '../../shared/api/aiTypes'
import { containsBookingRef, formatSupportAssistantTurn, trimHistory } from './aiConversationHistory'
import './aiSupport.css'

const FAQ_PROMPTS: ReadonlyArray<{ label: string; question: string }> = [
  { label: 'Đặt vé', question: 'Quy định đặt vé tối đa bao nhiêu ghế và đóng bán trước bao lâu?' },
  { label: 'Giữ ghế', question: 'Thời gian giữ ghế tạm thời là bao lâu và tải lại trang có gia hạn không?' },
  { label: 'Thanh toán', question: 'Chính sách thanh toán VNPay Sandbox và phát hành vé như thế nào?' },
  { label: 'Hủy vé & hoàn tiền', question: 'Chính sách hủy đặt chỗ và hoàn tiền 90% áp dụng trong điều kiện nào?' },
  { label: 'Lên xe & check-in', question: 'Quy định xem mã vé và check-in khi lên xe như thế nào?' },
]

type SupportErrorState = {
  status: number
  code: string
  reason: string | null
  message: string
  suggestedUseCase: string | null
  retryAfterSeconds: number | null
}

function formatVietnamDateTime(iso: string | null | undefined): string {
  if (!iso) return 'Chưa có thông tin'
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return iso
  return new Intl.DateTimeFormat('vi-VN', {
    timeZone: 'Asia/Ho_Chi_Minh',
    hour: '2-digit',
    minute: '2-digit',
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
  }).format(date)
}

function formatVnd(amount: number): string {
  return `${new Intl.NumberFormat('vi-VN').format(amount)} VND`
}

function formatTripStatus(status: string | null): string {
  switch (status) {
    case 'Scheduled':
    case 'SCHEDULED':
      return 'Đã lên lịch (Scheduled)'
    case 'Departed':
    case 'DEPARTED':
      return 'Đã khởi hành (Departed)'
    case 'Cancelled':
    case 'CANCELLED':
      return 'Đã hủy (Cancelled)'
    case 'Completed':
    case 'COMPLETED':
      return 'Đã hoàn thành (Completed)'
    default:
      return status ?? 'Chưa xác định'
  }
}

function formatBookingReason(reason: string): string {
  switch (reason) {
    case 'TRIP_NOT_SCHEDULED':
      return 'Chuyến không ở trạng thái mở bán'
    case 'BOOKING_CLOSED':
      return 'Đã qua mốc đóng bán 30 phút trước giờ xuất bến đầu tuyến'
    case 'ESSENTIAL_DATA_INCOMPLETE':
      return 'Thiếu dữ liệu vận hành thiết yếu'
    default:
      return reason
  }
}

function PublicTripFactsCard({ facts }: { facts: PublicTripFactsDto }) {
  const stopNameById = new Map(facts.stops.map(stop => [stop.id, stop.name ?? stop.id]))

  return (
    <div className="support-facts-card" aria-label="Thông tin chuyến xe công khai">
      <div className="support-meta-row">
        <strong>Mã chuyến: {facts.tripId}</strong>
        <span>· Nguồn: TripQueryPort (công khai)</span>
      </div>
      <div className="support-facts-grid">
        <div className="support-fact-item">
          <small>Tuyến</small>
          <b>{facts.routeName ?? 'Chưa có thông tin'}</b>
        </div>
        <div className="support-fact-item">
          <small>Trạng thái chuyến</small>
          <b>{formatTripStatus(facts.status)}</b>
        </div>
        <div className="support-fact-item">
          <small>Loại xe</small>
          <b>{facts.vehicleType ?? 'Chưa có thông tin'}</b>
        </div>
        <div className="support-fact-item">
          <small>Đóng bán vé lúc (giờ VN)</small>
          <b>{formatVietnamDateTime(facts.bookingClosesAt)}</b>
        </div>
      </div>

      {facts.bookingReasons.length > 0 && (
        <div>
          <strong>Lưu ý mở bán:</strong>
          <ul className="support-list">
            {facts.bookingReasons.map(reason => (
              <li key={reason}>{formatBookingReason(reason)}</li>
            ))}
          </ul>
        </div>
      )}

      {facts.stops.length > 0 && (
        <div>
          <strong>Điểm dừng theo thứ tự:</strong>
          <ul className="support-list">
            {facts.stops.map(stop => (
              <li key={stop.id}>
                #{stop.index + 1} {stop.name ?? stop.id} — Khởi hành:{' '}
                {formatVietnamDateTime(stop.plannedDepartureTime ?? stop.plannedArrivalTime)}
              </li>
            ))}
          </ul>
        </div>
      )}

      {facts.fares.length > 0 && (
        <div>
          <strong>Giá chặng đã xác minh:</strong>
          <ul className="support-list">
            {facts.fares.map(fare => (
              <li key={`${fare.fromStopId}-${fare.toStopId}`}>
                {stopNameById.get(fare.fromStopId) ?? fare.fromStopId} →{' '}
                {stopNameById.get(fare.toStopId) ?? fare.toStopId}: <b>{formatVnd(fare.fareAmountVnd)}</b>
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  )
}

function OwnedBookingFactsCard({ facts }: { facts: OwnedBookingFactsDto }) {
  return (
    <div className="support-facts-card" aria-label="Thông tin đặt chỗ của bạn">
      <div className="support-meta-row">
        <strong>Mã đặt chỗ: {facts.bookingReference}</strong>
        <span>· Hiển thị trực tiếp từ dữ liệu đã xác minh quyền sở hữu (không gửi sang AI)</span>
      </div>
      <div className="support-facts-grid">
        <div className="support-fact-item">
          <small>Hành trình</small>
          <b>
            {facts.routeName} ({facts.fromStopName} → {facts.toStopName})
          </b>
        </div>
        <div className="support-fact-item">
          <small>Giờ lên / xuống (giờ VN)</small>
          <b>
            {formatVietnamDateTime(facts.boardingTime)} — {formatVietnamDateTime(facts.alightingTime)}
          </b>
        </div>
        <div className="support-fact-item">
          <small>Trạng thái Booking</small>
          <b>{facts.bookingStatus}</b>
        </div>
        <div className="support-fact-item">
          <small>Trạng thái Payment</small>
          <b>{facts.paymentStatus ?? 'Chưa có giao dịch'}</b>
        </div>
        <div className="support-fact-item">
          <small>Trạng thái Refund</small>
          <b>{facts.refundStatuses.length > 0 ? facts.refundStatuses.join(', ') : 'Chưa phát sinh'}</b>
        </div>
        <div className="support-fact-item">
          <small>Trạng thái Đối soát</small>
          <b>
            {facts.reconciliationStatuses.length > 0
              ? facts.reconciliationStatuses.join(', ')
              : 'Chưa phát sinh'}
          </b>
        </div>
      </div>

      <div>
        <strong>Trạng thái từng ghế &amp; vé:</strong>
        <ul className="support-list">
          {facts.seats.map(seat => (
            <li key={seat.seatLabel}>
              Ghế <b>{seat.seatLabel}</b>: {seat.ticketStatus ?? 'Chưa phát hành vé'}
            </li>
          ))}
        </ul>
      </div>
    </div>
  )
}

export function AiCustomerSupportPage() {
  const session = useSession()
  const navigation = useNavigation()

  const [message, setMessage] = useState('')
  const [tripId, setTripId] = useState('')
  const [bookingReference, setBookingReference] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [response, setResponse] = useState<CustomerSupportResponse | null>(null)
  const [errorState, setErrorState] = useState<SupportErrorState | null>(null)
  const [history, setHistory] = useState<AiConversationTurn[]>([])
  const abortRef = useRef<AbortController | null>(null)
  const currentAccountId = session.user?.accountId ?? null
  const currentAccountIdRef = useRef<string | null>(currentAccountId)
  const sessionGenerationRef = useRef(0)

  useEffect(() => {
    const previousAccountId = currentAccountIdRef.current
    currentAccountIdRef.current = currentAccountId
    if (previousAccountId !== currentAccountId) {
      sessionGenerationRef.current += 1
      abortRef.current?.abort()
      abortRef.current = null
      setSubmitting(false)
      setMessage('')
      setBookingReference('')
      setErrorState(null)
      setHistory([])
      setResponse(prev => (prev?.bookingFacts ? null : prev))
    }
  }, [currentAccountId])

  useEffect(() => {
    return subscribeSessionLifecycle(event => {
      if (event.type === 'logout' || event.type === 'expired' || event.accountId !== currentAccountIdRef.current) {
        sessionGenerationRef.current += 1
        abortRef.current?.abort()
        abortRef.current = null
        setSubmitting(false)
        setMessage('')
        setBookingReference('')
        setErrorState(null)
        setHistory([])
        setResponse(prev => (prev?.bookingFacts ? null : prev))
      }
    })
  }, [])

  useEffect(() => {
    return () => {
      abortRef.current?.abort()
    }
  }, [])

  async function submitQuestion(nextMessage: string, nextTripId: string, nextBookingRef: string) {
    const trimmedMessage = nextMessage.trim()
    if (!trimmedMessage) {
      setResponse(null)
      setErrorState({
        status: 422,
        code: 'AI_UNSAFE_INPUT',
        reason: 'UNSAFE_INPUT',
        message: 'Vui lòng nhập câu hỏi bằng tiếng Việt trước khi gửi.',
        suggestedUseCase: 'UC-P04',
        retryAfterSeconds: null,
      })
      return
    }

    abortRef.current?.abort()
    const controller = new AbortController()
    abortRef.current = controller
    const requestGeneration = sessionGenerationRef.current
    const requestAccountId = currentAccountIdRef.current

    setSubmitting(true)
    setErrorState(null)
    setResponse(null)

    const isStaleRequest = () =>
      controller.signal.aborted ||
      requestGeneration !== sessionGenerationRef.current ||
      requestAccountId !== currentAccountIdRef.current

    const usedBookingRef = nextBookingRef.trim()
    const canShareHistory = !usedBookingRef && !containsBookingRef(trimmedMessage)
    try {
      const data = await askCustomerSupport(
        {
          message: trimmedMessage,
          tripId: nextTripId.trim() || null,
          bookingReference: usedBookingRef || null,
          history: canShareHistory ? history : undefined,
        },
        controller.signal,
      )
      if (isStaleRequest()) return
      setResponse(data)
      if (canShareHistory && !data.bookingFacts) {
        const assistantText = formatSupportAssistantTurn(data)
        setHistory(prev =>
          trimHistory([
            ...prev,
            { role: 'user', text: trimmedMessage },
            ...(assistantText ? [{ role: 'assistant' as const, text: assistantText }] : []),
          ]),
        )
      }
    } catch (error) {
      if (isAbortError(error) || isStaleRequest()) return
      if (error instanceof ApiClientError) {
        const fallback = extractSupportFallbackPayload(error.body)
        setErrorState({
          status: error.status,
          code: fallback?.code ?? error.body?.code ?? 'AI_SERVICE_UNAVAILABLE',
          reason: fallback?.reason ?? null,
          message: fallback?.message ?? error.message,
          suggestedUseCase: fallback?.suggestedUseCase ?? (error.status === 401 ? 'UC-P02' : 'UC-P04'),
          retryAfterSeconds: fallback?.retryAfterSeconds ?? error.retryAfterSeconds,
        })
      } else {
        setErrorState({
          status: 0,
          code: 'NETWORK_ERROR',
          reason: 'SERVICE_UNAVAILABLE',
          message: 'Không thể kết nối máy chủ trợ lý AI lúc này. Vui lòng thử lại hoặc dùng chức năng tra cứu chuẩn.',
          suggestedUseCase: 'UC-P04',
          retryAfterSeconds: null,
        })
      }
    } finally {
      if (!isStaleRequest()) {
        setSubmitting(false)
      }
    }
  }

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    void submitQuestion(message, tripId, bookingReference)
  }

  function handleQuickTopic(question: string) {
    setMessage(question)
    setTripId('')
    setBookingReference('')
    void submitQuestion(question, '', '')
  }

  function renderUseCaseActions(suggestedUseCase: string | null | undefined, isLoginRequired = false) {
    return (
      <div className="support-actions">
        {(isLoginRequired || suggestedUseCase === 'UC-P02') && !session.user && (
          <button
            type="button"
            className="primary-button"
            onClick={() => navigation.navigate('login', { returnTo: 'ai-assistant' })}
          >
            Đăng nhập ngay
          </button>
        )}
        {suggestedUseCase === 'UC-P06' || suggestedUseCase === 'UC-P10' ? (
          <button
            type="button"
            className="outline-button"
            onClick={() => navigation.navigate('my-bookings')}
          >
            Mở Đặt chỗ của tôi
          </button>
        ) : (
          <button
            type="button"
            className="outline-button"
            onClick={() => navigation.navigate('home')}
          >
            Mở Tìm chuyến
          </button>
        )}
      </div>
    )
  }

  return (
    <section className="page-section support-shell" aria-label="Hỗ trợ khách hàng bằng AI">
      <button type="button" className="back-link" onClick={() => navigation.navigate('home')}>
        ← Quay lại tìm chuyến
      </button>

      <div className="panel">
        <div className="support-header">
          <div>
            <span className="section-kicker">TRỢ LÝ HỖ TRỢ KHÁCH HÀNG</span>
            <h1>Hỏi đáp chính sách &amp; tra cứu hỗ trợ bằng AI</h1>
            <p>
              Giải đáp bằng tiếng Việt theo chính sách FAQ đã phê duyệt và thông tin công khai của
              chuyến xe. Tra cứu trạng thái đặt chỗ cá nhân yêu cầu đăng nhập tài khoản Hành khách
              chủ sở hữu.
            </p>
            <div className="support-scope-badges">
              <span className="support-badge support-badge-public">FAQ &amp; thông tin chuyến: Công khai</span>
              <span className="support-badge">
                {session.user
                  ? `Phiên hiện tại: ${session.user.fullName} (${session.user.role})`
                  : 'Đặt chỗ cá nhân: Cần đăng nhập'}
              </span>
              <span className="support-badge">Chỉ đọc · Không đặt, giữ ghế, thanh toán hay cam kết ghế</span>
            </div>
          </div>
        </div>
      </div>

      <div className="panel">
        <div className="support-topics" aria-label="Chủ đề FAQ nhanh">
          {FAQ_PROMPTS.map(item => (
            <button
              key={item.label}
              type="button"
              className="support-topic-chip"
              disabled={submitting}
              onClick={() => handleQuickTopic(item.question)}
            >
              {item.label}
            </button>
          ))}
        </div>

        <form className="support-form" onSubmit={handleSubmit}>
          <div className="field">
            <label htmlFor="support-question">Câu hỏi của bạn (tiếng Việt, tối đa 500 ký tự)</label>
            <textarea
              id="support-question"
              className="support-textarea"
              maxLength={500}
              value={message}
              onChange={event => setMessage(event.target.value)}
              disabled={submitting}
              placeholder="Ví dụ: Chính sách hủy đặt chỗ và hoàn tiền như thế nào? Hoặc nhập câu hỏi về chuyến xe / đặt chỗ của bạn..."
            />
          </div>

          <div className="support-ref-grid">
            <div className="field">
              <label htmlFor="support-trip-id">Mã chuyến xe UUID (tuỳ chọn · nhánh A8)</label>
              <input
                id="support-trip-id"
                type="text"
                value={tripId}
                onChange={event => setTripId(event.target.value)}
                disabled={submitting}
                placeholder="Ví dụ: 11111111-1111-4111-8111-111111111111"
              />
            </div>

            <div className="field">
              <label htmlFor="support-booking-ref">Mã đặt chỗ Booking (tuỳ chọn · nhánh A9, chỉ chủ sở hữu)</label>
              <input
                id="support-booking-ref"
                type="text"
                value={bookingReference}
                onChange={event => setBookingReference(event.target.value)}
                disabled={submitting}
                placeholder="Ví dụ: BK-2026-0001"
              />
            </div>
          </div>

          <div className="support-form-footer">
            <p className="support-hint">
              Không nhập email hoặc số điện thoại cá nhân vào khung hỏi AI. Không lưu lịch sử hội thoại trên máy chủ.
            </p>
            <div className="support-actions">
              <button
                type="button"
                className="outline-button"
                disabled={submitting}
                onClick={() => {
                  setMessage('')
                  setTripId('')
                  setBookingReference('')
                  setResponse(null)
                  setErrorState(null)
                  setHistory([])
                }}
              >
                Xóa nội dung
              </button>
              <button type="submit" className="primary-button" disabled={submitting}>
                {submitting ? 'Đang xử lý câu hỏi…' : 'Gửi câu hỏi'}
              </button>
            </div>
          </div>
        </form>
      </div>

      {submitting && (
        <div className="panel" role="status" aria-live="polite">
          Đang kiểm tra dữ liệu và chuẩn bị câu trả lời tiếng Việt (giới hạn tối đa 10 giây)…
        </div>
      )}

      {errorState && (
        <div className="support-alert" role="alert">
          <h2>
            {errorState.status === 401
              ? 'Cần đăng nhập để xem đặt chỗ cá nhân'
              : errorState.status === 404
                ? 'Không tìm thấy đặt chỗ thuộc quyền truy cập'
                : errorState.status === 429
                  ? 'Tạm chạm giới hạn yêu cầu trợ lý AI'
                  : errorState.status === 422
                    ? 'Câu hỏi chưa hợp lệ hoặc chứa thông tin cá nhân'
                    : errorState.status === 403
                      ? 'Không có quyền truy cập mục này'
                      : 'Trợ lý AI hiện không thể hoàn tất yêu cầu'}
          </h2>
          <p>{errorState.message}</p>
          {errorState.retryAfterSeconds !== null && errorState.retryAfterSeconds > 0 && (
            <p>
              Vui lòng thử lại sau khoảng <b>{errorState.retryAfterSeconds} giây</b>.
            </p>
          )}
          {renderUseCaseActions(errorState.suggestedUseCase, errorState.status === 401)}
        </div>
      )}

      {response && (
        <div className="panel support-result-panel" role="region" aria-label="Kết quả hỗ trợ AI">
          <div className="support-meta-row">
            <span className="support-badge">
              {response.status === 'Success'
                ? response.topicLabel ?? 'Kết quả hỗ trợ'
                : response.status === 'Clarification'
                  ? 'Cần làm rõ thông tin'
                  : 'Thông báo phạm vi hỗ trợ'}
            </span>
            <span>
              {response.sourceType === 'AI_CONVERSATION'
                ? 'Trợ lý AI · Hội thoại tự nhiên'
                : `Nguồn: ${response.sourceRef}`}
            </span>
          </div>

          <p className="support-answer-text">{response.answer}</p>

          {response.understoodSummary && (
            <div className="support-alert support-alert-info">
              <p>
                <strong>Hệ thống tạm hiểu:</strong> {response.understoodSummary}
              </p>
            </div>
          )}

          {response.contactChannel && (
            <div className="support-alert support-alert-info">
              <p>
                <strong>Kênh liên hệ chính thức của nhà xe:</strong> {response.contactChannel}
              </p>
            </div>
          )}

          {response.publicTripFacts && <PublicTripFactsCard facts={response.publicTripFacts} />}

          {response.bookingFacts && <OwnedBookingFactsCard facts={response.bookingFacts} />}

          {(response.status !== 'Success' || response.suggestedUseCase) &&
            renderUseCaseActions(response.suggestedUseCase)}
        </div>
      )}
    </section>
  )
}
