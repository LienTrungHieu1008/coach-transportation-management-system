import {
  useEffect,
  useRef,
  useState,
  type FormEvent,
  type KeyboardEvent as ReactKeyboardEvent,
} from 'react'
import { aiApi } from '../../shared/api/ai'
import { askCustomerSupport } from '../../shared/api/aiSupport'
import {
  extractSupportFallbackPayload,
  type CustomerSupportResponse,
  type OwnedBookingFactsDto,
  type PublicTripFactsDto,
} from '../../shared/api/aiSupportTypes'
import type {
  AiConversationTurn,
  AppliedCriteria,
  RecommendedTrip,
  TripRecommendationResponse,
  UnderstoodCriteria,
} from '../../shared/api/aiTypes'
import {
  containsBookingRef,
  formatSupportAssistantTurn,
  formatTripAssistantTurn,
  trimHistory,
} from './aiConversationHistory'
import { ApiClientError, isAbortError } from '../../shared/api/httpClient'
import { useNavigation } from '../../shared/navigation/navigationContext'
import type { AppRoute } from '../../shared/navigation/navigationTypes'
import { useSession } from '../../shared/session/sessionContext'
import { subscribeSessionLifecycle } from '../../shared/session/sessionEvents'
import { JourneyIcon } from '../journey/JourneyIcon'
import type { SelectedTripSummary } from '../journey/useJourneyState'
import './aiChatbot.css'

const MAX_INPUT_LENGTH = 500
const ZONE = 'Asia/Ho_Chi_Minh'

const AI_USAGE_NOTICES: ReadonlyArray<{ title: string; detail: string }> = [
  {
    title: 'Chỉ đọc dữ liệu xác minh',
    detail: 'Trợ lý AI chỉ hỗ trợ gợi ý chuyến và giải đáp thông tin — không tự giữ ghế, đặt vé hay thanh toán thay bạn.',
  },
  {
    title: 'Không nhập thông tin nhạy cảm',
    detail: 'Không nhập email, số điện thoại, mật khẩu hoặc thông tin thanh toán cá nhân vào khung chat.',
  },
  {
    title: 'Kiểm tra lại trước khi đặt vé',
    detail: 'Giờ chạy, giá chặng và tình trạng ghế thực tế luôn được đối chiếu lại tại bước Chi tiết chuyến và Sơ đồ ghế.',
  },
  {
    title: 'Tra cứu đặt chỗ cá nhân',
    detail: 'Nếu cần hỏi thông tin đơn đặt chỗ của riêng bạn, hãy đăng nhập tài khoản hành khách trước khi gửi yêu cầu.',
  },
]

function WarningTriangleIcon() {
  return (
    <svg
      className="ai-notice-icon"
      viewBox="0 0 24 24"
      aria-hidden="true"
      focusable="false"
    >
      <path
        d="M10.29 3.86 1.82 18a2 2 0 0 0 1.71 3h16.94a2 2 0 0 0 1.71-3L13.71 3.86a2 2 0 0 0-3.42 0Z"
        fill="#dc2626"
        stroke="#991b1b"
        strokeWidth="1.2"
        strokeLinejoin="round"
      />
      <path
        d="M12 8.5v5.2"
        stroke="#facc15"
        strokeWidth="2.3"
        strokeLinecap="round"
      />
      <circle cx="12" cy="17.2" r="1.35" fill="#facc15" />
    </svg>
  )
}

type ChatMode = 'trip-suggestion' | 'customer-support'

type ChatSuggestion = {
  id: string
  label: string
  text: string
}

const TRIP_SUGGESTIONS: ReadonlyArray<ChatSuggestion> = [
  {
    id: 'trip-1',
    label: 'Miền Đông → Đà Lạt ngày mai',
    text: 'Tìm xe từ Bến xe Miền Đông đi Đà Lạt ngày mai',
  },
  {
    id: 'trip-2',
    label: 'Xe sáng dưới 350k đi Đà Lạt',
    text: 'Tìm xe buổi sáng dưới 350k từ Bến xe Miền Đông đi Đà Lạt ngày mai',
  },
  {
    id: 'trip-3',
    label: 'Giường nằm đi Nha Trang cuối tuần',
    text: 'Gợi ý chuyến xe giường nằm từ Bến xe Miền Đông đi Nha Trang cuối tuần này',
  },
]

const SUPPORT_SUGGESTIONS: ReadonlyArray<ChatSuggestion> = [
  {
    id: 'sup-1',
    label: 'Thời gian giữ ghế?',
    text: 'Thời gian giữ ghế tạm thời là bao lâu và tải lại trang có gia hạn không?',
  },
  {
    id: 'sup-2',
    label: 'Hủy vé & hoàn tiền 90%',
    text: 'Chính sách hủy đặt chỗ và hoàn tiền 90% áp dụng trong điều kiện nào?',
  },
  {
    id: 'sup-3',
    label: 'Quy định đặt vé tối đa',
    text: 'Quy định đặt vé tối đa bao nhiêu ghế và đóng bán trước bao lâu?',
  },
  {
    id: 'sup-4',
    label: 'Thanh toán VNPay & vé',
    text: 'Chính sách thanh toán VNPay Sandbox và phát hành vé như thế nào?',
  },
  {
    id: 'sup-5',
    label: 'Quy định lên xe & check-in',
    text: 'Quy định xem mã vé và check-in khi lên xe như thế nào?',
  },
]

const CHAT_EMOJIS: ReadonlyArray<{ symbol: string; label: string }> = [
  { symbol: '😊', label: 'Mỉm cười' },
  { symbol: '👋', label: 'Xin chào' },
  { symbol: '👍', label: 'Đồng ý' },
  { symbol: '🙏', label: 'Cảm ơn' },
  { symbol: '🚌', label: 'Xe khách' },
  { symbol: '🎫', label: 'Vé xe' },
  { symbol: '💺', label: 'Ghế ngồi' },
  { symbol: '📍', label: 'Điểm đón trả' },
  { symbol: '⏰', label: 'Giờ chạy' },
  { symbol: '📅', label: 'Ngày đi' },
  { symbol: '💰', label: 'Giá vé' },
  { symbol: '✨', label: 'Gợi ý' },
  { symbol: '❓', label: 'Hỏi đáp' },
  { symbol: '🧳', label: 'Hành lý' },
  { symbol: '🎉', label: 'Tuyệt vời' },
  { symbol: '😄', label: 'Vui vẻ' },
  { symbol: '🤔', label: 'Đang cân nhắc' },
  { symbol: '👌', label: 'Ổn rồi' },
]

type ChatFallbackPayload = {
  title: string
  message: string
  canRetry: boolean
  retryPrompt?: string
  retryMode?: ChatMode
  retryTripId?: string
  retryBookingRef?: string
  suggestedUseCase: string | null
  retryAfterSeconds: number | null
  loginRequired?: boolean
}

type ChatMessage =
  | {
      id: string
      sender: 'user'
      mode: ChatMode
      text: string
      createdAt: string
      refMeta?: { tripId?: string; bookingReference?: string }
    }
  | {
      id: string
      sender: 'assistant'
      kind: 'welcome'
      text: string
      createdAt: string
    }
  | {
      id: string
      sender: 'assistant'
      kind: 'trip-result'
      response: TripRecommendationResponse
      createdAt: string
    }
  | {
      id: string
      sender: 'assistant'
      kind: 'support-result'
      response: CustomerSupportResponse
      createdAt: string
    }
  | {
      id: string
      sender: 'assistant'
      kind: 'error'
      fallback: ChatFallbackPayload
      createdAt: string
    }

export type AiChatbotWidgetProps = {
  onSelectTrip: (trip: SelectedTripSummary) => void
  onOpenManualSearch: () => void
  currentRoute: AppRoute
}

const money = (amount: number) => `${new Intl.NumberFormat('vi-VN').format(amount)}đ`

const formatClock = (iso: string) =>
  new Intl.DateTimeFormat('vi-VN', {
    timeZone: ZONE,
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }).format(new Date(iso))

const formatVietnamDateTime = (iso: string | null | undefined): string => {
  if (!iso) return 'Chưa có thông tin'
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return iso
  return new Intl.DateTimeFormat('vi-VN', {
    timeZone: ZONE,
    hour: '2-digit',
    minute: '2-digit',
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
  }).format(date)
}

function formatTripStatus(status: string | null): string {
  switch (status) {
    case 'Scheduled':
    case 'SCHEDULED':
      return 'Đã lên lịch'
    case 'Departed':
    case 'DEPARTED':
      return 'Đã khởi hành'
    case 'Cancelled':
    case 'CANCELLED':
      return 'Đã hủy'
    case 'Completed':
    case 'COMPLETED':
      return 'Đã hoàn thành'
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

function toSelectedTripSummary(trip: RecommendedTrip): SelectedTripSummary {
  return {
    tripId: trip.tripId,
    route: { name: trip.routeName },
    fromStop: { id: trip.fromStopId, name: trip.fromStopName },
    toStop: { id: trip.toStopId, name: trip.toStopName },
  }
}

function describeTripError(
  error: unknown,
  retryPrompt: string,
): ChatFallbackPayload {
  if (error instanceof ApiClientError) {
    if (error.status === 429 || error.body?.code === 'AI_LIMIT_REACHED') {
      const waitText =
        error.retryAfterSeconds !== null
          ? ` Vui lòng thử lại sau khoảng ${error.retryAfterSeconds} giây hoặc dùng tìm chuyến thủ công.`
          : ' Vui lòng thử lại sau hoặc dùng tìm chuyến thủ công.'
      return {
        title: 'Đã chạm giới hạn yêu cầu AI',
        message: `${error.body?.message ?? 'Trợ lý AI tạm chạm giới hạn yêu cầu.'}${waitText}`,
        canRetry: false,
        suggestedUseCase: 'UC-P04',
        retryAfterSeconds: error.retryAfterSeconds,
      }
    }
    if (error.body?.code === 'AI_TIMEOUT') {
      return {
        title: 'Trợ lý AI phản hồi quá thời gian',
        message:
          error.body.message ||
          'Trợ lý AI phản hồi quá 10 giây. Bạn có thể thử lại hoặc chuyển sang tìm chuyến thủ công.',
        canRetry: true,
        retryPrompt,
        retryMode: 'trip-suggestion',
        suggestedUseCase: 'UC-P04',
        retryAfterSeconds: null,
      }
    }
    if (error.status === 422 || error.body?.code === 'AI_UNSAFE_INPUT') {
      return {
        title: 'Nội dung yêu cầu chưa phù hợp',
        message:
          error.body?.message ??
          'Không nhập email, số điện thoại hoặc nội dung không an toàn vào trợ lý AI.',
        canRetry: false,
        suggestedUseCase: 'UC-P04',
        retryAfterSeconds: null,
      }
    }
    if (error.status === 400) {
      return {
        title: 'Yêu cầu chưa hợp lệ',
        message: error.body?.message ?? 'Vui lòng nhập mô tả hành trình bằng tiếng Việt.',
        canRetry: false,
        suggestedUseCase: 'UC-P04',
        retryAfterSeconds: null,
      }
    }
    if (error.status === 503 || error.kind === 'unavailable') {
      return {
        title: 'Trợ lý AI tạm thời không khả dụng',
        message:
          error.body?.message ??
          'Dịch vụ gợi ý chuyến hoặc dữ liệu chuyến hiện không phản hồi. Hãy dùng tìm chuyến thủ công.',
        canRetry: true,
        retryPrompt,
        retryMode: 'trip-suggestion',
        suggestedUseCase: 'UC-P04',
        retryAfterSeconds: null,
      }
    }
    if (error.kind === 'network') {
      return {
        title: 'Không thể kết nối máy chủ',
        message: 'Hãy kiểm tra kết nối mạng và thử lại hoặc dùng tìm chuyến thủ công.',
        canRetry: true,
        retryPrompt,
        retryMode: 'trip-suggestion',
        suggestedUseCase: 'UC-P04',
        retryAfterSeconds: null,
      }
    }
  }
  return {
    title: 'Không thể tạo gợi ý chuyến lúc này',
    message: 'Đã xảy ra lỗi ngoài dự kiến. Vui lòng thử lại hoặc chuyển sang tìm chuyến thủ công.',
    canRetry: true,
    retryPrompt,
    retryMode: 'trip-suggestion',
    suggestedUseCase: 'UC-P04',
    retryAfterSeconds: null,
  }
}

function describeSupportError(
  error: unknown,
  retryPrompt: string,
  retryTripId: string,
  retryBookingRef: string,
): ChatFallbackPayload {
  if (error instanceof ApiClientError) {
    const fallback = extractSupportFallbackPayload(error.body)
    const retryAfter = fallback?.retryAfterSeconds ?? error.retryAfterSeconds
    const status = error.status

    if (status === 401 || fallback?.reason === 'LOGIN_REQUIRED') {
      return {
        title: 'Cần đăng nhập tài khoản Hành khách',
        message:
          fallback?.message ??
          'Vui lòng đăng nhập tài khoản Hành khách để tra cứu thông tin đặt chỗ cá nhân.',
        canRetry: false,
        suggestedUseCase: 'UC-P02',
        retryAfterSeconds: null,
        loginRequired: true,
      }
    }
    if (status === 404 || fallback?.reason === 'BOOKING_INACCESSIBLE') {
      return {
        title: 'Không tìm thấy đặt chỗ thuộc quyền truy cập',
        message:
          fallback?.message ??
          'Không tìm thấy đặt chỗ phù hợp với tài khoản hiện tại. Vui lòng kiểm tra lại mã đặt chỗ.',
        canRetry: false,
        suggestedUseCase: fallback?.suggestedUseCase ?? 'UC-P06',
        retryAfterSeconds: null,
      }
    }
    if (status === 429 || fallback?.code === 'AI_LIMIT_REACHED') {
      const waitNote =
        retryAfter !== null ? ` Vui lòng thử lại sau khoảng ${retryAfter} giây.` : ''
      return {
        title: 'Đã chạm giới hạn yêu cầu AI',
        message: `${fallback?.message ?? 'Trợ lý AI đã chạm giới hạn yêu cầu.'}${waitNote}`,
        canRetry: false,
        suggestedUseCase: fallback?.suggestedUseCase ?? 'UC-P04',
        retryAfterSeconds: retryAfter,
      }
    }
    if (status === 422 || fallback?.code === 'AI_UNSAFE_INPUT') {
      return {
        title: 'Nội dung câu hỏi chưa phù hợp',
        message:
          fallback?.message ??
          'Không nhập email, số điện thoại hoặc nội dung không an toàn vào khung chat.',
        canRetry: false,
        suggestedUseCase: fallback?.suggestedUseCase ?? 'UC-P04',
        retryAfterSeconds: null,
      }
    }
    if (status === 403) {
      return {
        title: 'Phạm vi hỗ trợ dành cho Hành khách',
        message: fallback?.message ?? 'Tính năng hỗ trợ khách hàng AI chỉ dành cho Hành khách.',
        canRetry: false,
        suggestedUseCase: 'UC-P04',
        retryAfterSeconds: null,
      }
    }
    return {
      title: fallback?.reason === 'TIMEOUT' ? 'Trợ lý AI phản hồi quá thời gian' : 'Trợ lý AI tạm thời không khả dụng',
      message:
        fallback?.message ??
        error.message ??
        'Dịch vụ hỗ trợ AI hiện chưa phản hồi. Bạn có thể thử lại hoặc dùng chức năng tra cứu chuẩn.',
      canRetry: status === 503 || error.kind === 'network' || error.kind === 'unavailable',
      retryPrompt,
      retryMode: 'customer-support',
      retryTripId,
      retryBookingRef,
      suggestedUseCase: fallback?.suggestedUseCase ?? 'UC-P04',
      retryAfterSeconds: null,
    }
  }

  return {
    title: 'Không thể kết nối máy chủ trợ lý AI',
    message: 'Vui lòng kiểm tra kết nối mạng và thử lại hoặc dùng chức năng tra cứu chuẩn.',
    canRetry: true,
    retryPrompt,
    retryMode: 'customer-support',
    retryTripId,
    retryBookingRef,
    suggestedUseCase: 'UC-P04',
    retryAfterSeconds: null,
  }
}

/** Temporary chatbot launcher icon — isolated so custom artwork can replace it easily later. */
function ChatbotLauncherIcon() {
  return (
    <svg
      className="ai-fab-svg"
      viewBox="0 0 28 28"
      fill="none"
      aria-hidden="true"
      focusable="false"
    >
      <path
        d="M5 12.5C5 7.8 8.9 4 14 4s9 3.8 9 8.5c0 4.7-3.9 8.5-9 8.5-1.3 0-2.6-.25-3.75-.72L5.5 22l1.2-3.75C5.62 16.72 5 14.7 5 12.5Z"
        stroke="currentColor"
        strokeWidth="2"
        strokeLinejoin="round"
      />
      <circle cx="10.5" cy="12.5" r="1.4" fill="currentColor" />
      <circle cx="14" cy="12.5" r="1.4" fill="currentColor" />
      <circle cx="17.5" cy="12.5" r="1.4" fill="currentColor" />
      <path
        d="M21.5 3.5 22.3 5.7 24.5 6.5 22.3 7.3 21.5 9.5 20.7 7.3 18.5 6.5 20.7 5.7 21.5 3.5Z"
        fill="#D2ED3B"
      />
    </svg>
  )
}

/** Transport coach bus SVG icon for the chat Send button. */
function TransportBusSendIcon() {
  return (
    <svg
      className="ai-send-bus-svg"
      viewBox="0 0 28 24"
      fill="none"
      aria-hidden="true"
      focusable="false"
    >
      {/* Motion wind trails */}
      <path
        d="M1.5 8.5h4M1 12.5h3.2M2.5 16.5h2.5"
        stroke="currentColor"
        strokeWidth="1.7"
        strokeLinecap="round"
        opacity="0.72"
      />
      {/* Coach bus body facing right */}
      <path
        d="M7.5 6.5A2.5 2.5 0 0 1 10 4h11.2a3 3 0 0 1 2.88 2.18l1.25 4.4c.11.4.17.81.17 1.22V16a2 2 0 0 1-2 2h-1.2a2.3 2.3 0 0 1-4.6 0h-4.4a2.3 2.3 0 0 1-4.6 0H8.5a1 1 0 0 1-1-1V6.5Z"
        stroke="currentColor"
        strokeWidth="1.8"
        strokeLinejoin="round"
      />
      {/* Windows & windshield */}
      <path
        d="M7.8 11.2h17.4M12.5 4.2v7M17.8 4.2v7"
        stroke="currentColor"
        strokeWidth="1.5"
        strokeLinecap="round"
      />
      {/* Headlight */}
      <circle cx="23" cy="14.3" r="1.05" fill="#D2ED3B" />
      {/* Wheels */}
      <circle cx="11" cy="18" r="2.1" fill="currentColor" />
      <circle cx="20" cy="18" r="2.1" fill="currentColor" />
    </svg>
  )
}

function EmojiPickerIcon() {
  return (
    <svg
      className="ai-tool-svg"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.85"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
      focusable="false"
    >
      <circle cx="12" cy="12" r="9.2" />
      <path d="M8.5 14.5c.9 1.3 2.1 2 3.5 2s2.6-.7 3.5-2" />
      <circle cx="9" cy="10" r="1" fill="currentColor" stroke="none" />
      <circle cx="15" cy="10" r="1" fill="currentColor" stroke="none" />
    </svg>
  )
}

function CriteriaChips({ criteria }: { criteria: AppliedCriteria }) {
  return (
    <div className="ai-chat-chips" aria-label="Tiêu chí đã áp dụng">
      <span className="ai-chat-chip-pill">
        {criteria.fromStopName} → {criteria.toStopName}
      </span>
      <span className="ai-chat-chip-pill">Ngày {criteria.boardingDate}</span>
      {(criteria.earliestBoardingTime || criteria.latestBoardingTime) && (
        <span className="ai-chat-chip-pill">
          {criteria.earliestBoardingTime ?? '00:00'}–{criteria.latestBoardingTime ?? '23:59'}
        </span>
      )}
      {criteria.maxFareAmountVnd !== null && (
        <span className="ai-chat-chip-pill">≤ {money(criteria.maxFareAmountVnd)}</span>
      )}
      {criteria.vehicleType && <span className="ai-chat-chip-pill">{criteria.vehicleType}</span>}
    </div>
  )
}

function UnderstoodChips({ understood }: { understood: UnderstoodCriteria }) {
  const entries: string[] = []
  if (understood.fromStopName) entries.push(`Đón: ${understood.fromStopName}`)
  if (understood.toStopName) entries.push(`Trả: ${understood.toStopName}`)
  if (understood.boardingDate) entries.push(`Ngày: ${understood.boardingDate}`)
  if (understood.earliestBoardingTime || understood.latestBoardingTime) {
    entries.push(`Giờ: ${understood.earliestBoardingTime ?? '...'}–${understood.latestBoardingTime ?? '...'}`)
  }
  if (understood.maxFareAmountVnd !== null) {
    entries.push(`Ngân sách: ≤ ${money(understood.maxFareAmountVnd)}`)
  }
  if (understood.vehicleType) entries.push(`Xe: ${understood.vehicleType}`)
  if (entries.length === 0) return null

  return (
    <div className="ai-chat-chips">
      {entries.map(item => (
        <span className="ai-chat-chip-pill" key={item}>
          {item}
        </span>
      ))}
    </div>
  )
}

function CompactTripFacts({ facts }: { facts: PublicTripFactsDto }) {
  const stopNameById = new Map(facts.stops.map(s => [s.id, s.name ?? s.id]))
  return (
    <div className="ai-chat-facts-card" aria-label="Thông tin chuyến xe công khai">
      <div className="ai-chat-facts-head">
        <strong>{facts.routeName ?? 'Thông tin chuyến xe'}</strong>
        <span className="ai-chat-status-tag">{formatTripStatus(facts.status)}</span>
      </div>
      <div className="ai-chat-facts-meta">
        <span>Xe: {facts.vehicleType ?? 'Chưa rõ'}</span>
        <span>Đóng bán: {formatVietnamDateTime(facts.bookingClosesAt)}</span>
      </div>
      {facts.bookingReasons.length > 0 && (
        <ul className="ai-chat-facts-list">
          {facts.bookingReasons.map(reason => (
            <li key={reason}>{formatBookingReason(reason)}</li>
          ))}
        </ul>
      )}
      {facts.stops.length > 0 && (
        <div className="ai-chat-facts-sub">
          <small>Điểm dừng:</small>
          <ul className="ai-chat-facts-list">
            {facts.stops.map(stop => (
              <li key={stop.id}>
                #{stop.index + 1} {stop.name ?? stop.id} (
                {formatVietnamDateTime(stop.plannedDepartureTime ?? stop.plannedArrivalTime)})
              </li>
            ))}
          </ul>
        </div>
      )}
      {facts.fares.length > 0 && (
        <div className="ai-chat-facts-sub">
          <small>Giá chặng xác minh:</small>
          <ul className="ai-chat-facts-list">
            {facts.fares.map(fare => (
              <li key={`${fare.fromStopId}-${fare.toStopId}`}>
                {stopNameById.get(fare.fromStopId) ?? fare.fromStopId} →{' '}
                {stopNameById.get(fare.toStopId) ?? fare.toStopId}: <b>{money(fare.fareAmountVnd)}</b>
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  )
}

function CompactBookingFacts({ facts }: { facts: OwnedBookingFactsDto }) {
  return (
    <div className="ai-chat-facts-card ai-chat-facts-booking" aria-label="Thông tin đặt chỗ của bạn">
      <div className="ai-chat-facts-head">
        <strong>Mã đơn: {facts.bookingReference}</strong>
        <span className="ai-chat-status-tag">{facts.bookingStatus}</span>
      </div>
      <p className="ai-chat-facts-route">
        {facts.routeName} ({facts.fromStopName} → {facts.toStopName})
      </p>
      <div className="ai-chat-facts-meta">
        <span>Lên xe: {formatVietnamDateTime(facts.boardingTime)}</span>
        <span>Thanh toán: {facts.paymentStatus ?? 'Chưa có giao dịch'}</span>
        <span>
          Hoàn tiền: {facts.refundStatuses.length > 0 ? facts.refundStatuses.join(', ') : 'Chưa phát sinh'}
        </span>
        <span>
          Đối soát:{' '}
          {facts.reconciliationStatuses.length > 0
            ? facts.reconciliationStatuses.join(', ')
            : 'Chưa phát sinh'}
        </span>
      </div>
      <div className="ai-chat-facts-sub">
        <small>Ghế &amp; vé (hiển thị trực tiếp, không gửi sang AI):</small>
        <ul className="ai-chat-facts-list">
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

function createWelcomeMessage(mode: ChatMode): ChatMessage {
  return {
    id: `welcome-${mode}`,
    sender: 'assistant',
    kind: 'welcome',
    text:
      mode === 'trip-suggestion'
        ? 'Xin chào! Mình là Trợ lý gợi ý chuyến BusTrip. Bạn cứ nhắn điểm đón, điểm trả và ngày dự kiến đi (thêm khung giờ, ngân sách hoặc loại xe nếu muốn) để mình tìm chuyến phù hợp nhé!'
        : 'Xin chào! Mình là Trợ lý hỗ trợ khách hàng BusTrip. Bạn có thể hỏi về quy định đặt vé, giữ ghế, thanh toán, hủy/hoàn tiền, check-in, hoặc đính kèm mã đặt chỗ/mã chuyến để tra cứu nhé!',
    createdAt: new Date().toISOString(),
  }
}

function purgePrivateBookingMessages(list: ChatMessage[]): ChatMessage[] {
  return list.filter(
    msg =>
      !(msg.sender === 'assistant' && msg.kind === 'support-result' && msg.response.bookingFacts) &&
      !(msg.sender === 'user' && msg.refMeta?.bookingReference),
  )
}

export function AiChatbotWidget({
  onSelectTrip,
  onOpenManualSearch,
  currentRoute,
}: AiChatbotWidgetProps) {
  const session = useSession()
  const navigation = useNavigation()

  const [open, setOpen] = useState(false)
  const [mode, setMode] = useState<ChatMode>('trip-suggestion')
  const [messagesByMode, setMessagesByMode] = useState<Record<ChatMode, ChatMessage[]>>(() => ({
    'trip-suggestion': [createWelcomeMessage('trip-suggestion')],
    'customer-support': [createWelcomeMessage('customer-support')],
  }))
  const [inputsByMode, setInputsByMode] = useState<Record<ChatMode, string>>({
    'trip-suggestion': '',
    'customer-support': '',
  })
  const [showRefs, setShowRefs] = useState(false)
  const [tripIdRef, setTripIdRef] = useState('')
  const [bookingRef, setBookingRef] = useState('')
  const [emojiOpen, setEmojiOpen] = useState(false)
  const [noticeOpen, setNoticeOpen] = useState(false)
  const [loadingByMode, setLoadingByMode] = useState<Record<ChatMode, boolean>>({
    'trip-suggestion': false,
    'customer-support': false,
  })
  const [localNotice, setLocalNotice] = useState('')

  const abortRefs = useRef<Record<ChatMode, AbortController | null>>({
    'trip-suggestion': null,
    'customer-support': null,
  })
  const messagesEndRef = useRef<HTMLDivElement>(null)
  const inputRef = useRef<HTMLTextAreaElement>(null)
  const emojiPopoverRef = useRef<HTMLDivElement>(null)
  const emojiBtnRef = useRef<HTMLButtonElement>(null)
  const noticePopoverRef = useRef<HTMLDivElement>(null)
  const noticeBtnRef = useRef<HTMLButtonElement>(null)
  const launcherBtnRef = useRef<HTMLButtonElement>(null)
  const msgCounterRef = useRef(1)

  const currentAccountId = session.user?.accountId ?? null
  const currentAccountIdRef = useRef<string | null>(currentAccountId)
  const sessionGenerationRef = useRef(0)

  const messages = messagesByMode[mode]
  const inputValue = inputsByMode[mode]
  const loading = loadingByMode[mode]

  const appendMessage = (targetMode: ChatMode, message: ChatMessage) => {
    setMessagesByMode(prev => ({
      ...prev,
      [targetMode]: [...prev[targetMode], message],
    }))
  }

  const setInputForMode = (targetMode: ChatMode, value: string | ((prev: string) => string)) => {
    setInputsByMode(prev => ({
      ...prev,
      [targetMode]: typeof value === 'function' ? value(prev[targetMode]) : value,
    }))
  }

  const nextId = (prefix: string) => {
    msgCounterRef.current += 1
    return `${prefix}-${msgCounterRef.current}`
  }

  // Clear private booking messages and reference when account changes/logs out/expires.
  useEffect(() => {
    const previousAccountId = currentAccountIdRef.current
    currentAccountIdRef.current = currentAccountId
    if (previousAccountId !== currentAccountId) {
      sessionGenerationRef.current += 1
      abortRefs.current['customer-support']?.abort()
      abortRefs.current['customer-support'] = null
      setLoadingByMode(prev => ({ ...prev, 'customer-support': false }))
      setBookingRef('')
      setMessagesByMode(prev => ({
        ...prev,
        'customer-support': purgePrivateBookingMessages(prev['customer-support']),
      }))
    }
  }, [currentAccountId])

  useEffect(() => {
    return subscribeSessionLifecycle(event => {
      if (event.type === 'logout' || event.type === 'expired' || event.accountId !== currentAccountIdRef.current) {
        sessionGenerationRef.current += 1
        abortRefs.current['customer-support']?.abort()
        abortRefs.current['customer-support'] = null
        setLoadingByMode(prev => ({ ...prev, 'customer-support': false }))
        setBookingRef('')
        setMessagesByMode(prev => ({
          ...prev,
          'customer-support': purgePrivateBookingMessages(prev['customer-support']),
        }))
      }
    })
  }, [])

  useEffect(() => {
    const activeAbortRefs = abortRefs.current
    return () => {
      activeAbortRefs['trip-suggestion']?.abort()
      activeAbortRefs['customer-support']?.abort()
    }
  }, [])

  // Auto-scroll to newest message.
  useEffect(() => {
    if (!open) return
    messagesEndRef.current?.scrollIntoView?.({ behavior: 'smooth', block: 'end' })
  }, [messages, loading, open, mode])

  // Focus input when dialog opens.
  useEffect(() => {
    if (open) {
      window.requestAnimationFrame(() => inputRef.current?.focus())
    }
  }, [open])

  // Close emoji popover or usage notice on outside click.
  useEffect(() => {
    if (!emojiOpen && !noticeOpen) return
    const onPointerDown = (event: MouseEvent) => {
      const target = event.target as Node | null
      if (
        emojiOpen &&
        emojiPopoverRef.current &&
        !emojiPopoverRef.current.contains(target) &&
        emojiBtnRef.current &&
        !emojiBtnRef.current.contains(target)
      ) {
        setEmojiOpen(false)
      }
      if (
        noticeOpen &&
        noticePopoverRef.current &&
        !noticePopoverRef.current.contains(target) &&
        noticeBtnRef.current &&
        !noticeBtnRef.current.contains(target)
      ) {
        setNoticeOpen(false)
      }
    }
    document.addEventListener('mousedown', onPointerDown)
    return () => document.removeEventListener('mousedown', onPointerDown)
  }, [emojiOpen, noticeOpen])

  // Escape closes popovers first, then chat window.
  useEffect(() => {
    if (!open) return
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key !== 'Escape') return
      event.preventDefault()
      if (noticeOpen) {
        setNoticeOpen(false)
        noticeBtnRef.current?.focus()
        return
      }
      if (emojiOpen) {
        setEmojiOpen(false)
        emojiBtnRef.current?.focus()
        return
      }
      setOpen(false)
      launcherBtnRef.current?.focus()
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [open, emojiOpen, noticeOpen])

  async function sendChatMessage(
    rawText: string,
    targetMode: ChatMode = mode,
    overrideTripId?: string,
    overrideBookingRef?: string,
  ) {
    const trimmed = rawText.trim()
    if (!trimmed) {
      setLocalNotice(
        targetMode === 'trip-suggestion'
          ? 'Vui lòng nhập mô tả hành trình bằng tiếng Việt trước khi gửi.'
          : 'Vui lòng nhập câu hỏi bằng tiếng Việt trước khi gửi.',
      )
      return
    }
    if (trimmed.length > MAX_INPUT_LENGTH) {
      setLocalNotice(`Tin nhắn tối đa ${MAX_INPUT_LENGTH} ký tự.`)
      return
    }

    const usedTripId = (overrideTripId ?? (targetMode === 'customer-support' ? tripIdRef : '')).trim()
    const usedBookingRef = (overrideBookingRef ?? (targetMode === 'customer-support' ? bookingRef : '')).trim()
    const nowIso = new Date().toISOString()

    abortRefs.current[targetMode]?.abort()
    const controller = new AbortController()
    abortRefs.current[targetMode] = controller
    const requestGeneration = sessionGenerationRef.current
    const requestAccountId = currentAccountIdRef.current

    const isStale = () =>
      controller.signal.aborted ||
      (targetMode === 'customer-support' &&
        (requestGeneration !== sessionGenerationRef.current ||
          requestAccountId !== currentAccountIdRef.current))

    setLocalNotice('')
    setEmojiOpen(false)
    setInputForMode(targetMode, '')
    setLoadingByMode(prev => ({ ...prev, [targetMode]: true }))
    appendMessage(targetMode, {
      id: nextId('user'),
      sender: 'user',
      mode: targetMode,
      text: trimmed,
      createdAt: nowIso,
      refMeta:
        usedTripId || usedBookingRef
          ? {
              tripId: usedTripId || undefined,
              bookingReference: usedBookingRef || undefined,
            }
          : undefined,
    })

    try {
      if (targetMode === 'trip-suggestion') {
        const tripHistory: AiConversationTurn[] = trimHistory(
          messagesByMode['trip-suggestion'].flatMap<AiConversationTurn>(msg => {
            if (msg.sender === 'user') return [{ role: 'user', text: msg.text }]
            if (msg.sender === 'assistant' && msg.kind === 'trip-result') {
              const text = formatTripAssistantTurn(msg.response)
              return text ? [{ role: 'assistant', text }] : []
            }
            return []
          }),
        )
        const response = await aiApi.recommendTrips(trimmed, controller.signal, tripHistory)
        if (isStale()) return
        appendMessage(targetMode, {
          id: nextId('ai'),
          sender: 'assistant',
          kind: 'trip-result',
          response,
          createdAt: new Date().toISOString(),
        })
      } else {
        const supportList = messagesByMode['customer-support']
        const includeHistory = !usedBookingRef && !containsBookingRef(trimmed)
        const supportHistory: AiConversationTurn[] = includeHistory
          ? trimHistory(
              supportList.flatMap<AiConversationTurn>((msg, idx) => {
                if (msg.sender === 'user') {
                  if (msg.refMeta?.bookingReference || containsBookingRef(msg.text)) {
                    return []
                  }
                  const nextMsg = supportList[idx + 1]
                  if (nextMsg?.sender === 'assistant' && nextMsg.kind === 'support-result' && nextMsg.response.bookingFacts) {
                    return []
                  }
                  return [{ role: 'user', text: msg.text }]
                }
                if (msg.sender === 'assistant' && msg.kind === 'support-result') {
                  const text = formatSupportAssistantTurn(msg.response)
                  return text ? [{ role: 'assistant', text }] : []
                }
                return []
              }),
            )
          : []
        const response = await askCustomerSupport(
          {
            message: trimmed,
            tripId: usedTripId || null,
            bookingReference: usedBookingRef || null,
            history: supportHistory,
          },
          controller.signal,
        )
        if (isStale()) return
        appendMessage(targetMode, {
          id: nextId('ai'),
          sender: 'assistant',
          kind: 'support-result',
          response,
          createdAt: new Date().toISOString(),
        })
      }
    } catch (error) {
      if (isAbortError(error) || isStale()) return
      const fallback =
        targetMode === 'trip-suggestion'
          ? describeTripError(error, trimmed)
          : describeSupportError(error, trimmed, usedTripId, usedBookingRef)
      appendMessage(targetMode, {
        id: nextId('err'),
        sender: 'assistant',
        kind: 'error',
        fallback,
        createdAt: new Date().toISOString(),
      })
    } finally {
      if (!isStale()) {
        setLoadingByMode(prev => ({ ...prev, [targetMode]: false }))
      }
    }
  }

  function handleFormSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    void sendChatMessage(inputValue, mode)
  }

  function handleTextareaKeyDown(event: ReactKeyboardEvent<HTMLTextAreaElement>) {
    if (event.key === 'Enter' && !event.shiftKey) {
      event.preventDefault()
      if (!loading) {
        void sendChatMessage(inputValue, mode)
      }
    }
  }

  function handleInsertEmoji(symbol: string) {
    setLocalNotice('')
    const textarea = inputRef.current
    if (!textarea) {
      setInputForMode(mode, prev =>
        prev.length + symbol.length <= MAX_INPUT_LENGTH ? `${prev}${symbol}` : prev,
      )
      setEmojiOpen(false)
      return
    }
    const start = textarea.selectionStart ?? inputValue.length
    const end = textarea.selectionEnd ?? inputValue.length
    const nextValue = `${inputValue.slice(0, start)}${symbol}${inputValue.slice(end)}`
    if (nextValue.length > MAX_INPUT_LENGTH) {
      setLocalNotice(`Tin nhắn tối đa ${MAX_INPUT_LENGTH} ký tự.`)
      return
    }
    setInputForMode(mode, nextValue)
    setEmojiOpen(false)
    window.requestAnimationFrame(() => {
      textarea.focus()
      const cursor = start + symbol.length
      textarea.setSelectionRange(cursor, cursor)
    })
  }

  function handleResetConversation() {
    abortRefs.current[mode]?.abort()
    abortRefs.current[mode] = null
    setLoadingByMode(prev => ({ ...prev, [mode]: false }))
    setLocalNotice('')
    setEmojiOpen(false)
    setInputForMode(mode, '')
    if (mode === 'customer-support') {
      setTripIdRef('')
      setBookingRef('')
    }
    setMessagesByMode(prev => ({
      ...prev,
      [mode]: [createWelcomeMessage(mode)],
    }))
  }

  function handlePickTrip(trip: RecommendedTrip) {
    onSelectTrip(toSelectedTripSummary(trip))
    setOpen(false)
  }

  function handleManualSearch() {
    onOpenManualSearch()
    setOpen(false)
  }

  function handleOpenMyBookings() {
    navigation.navigate('my-bookings')
    setOpen(false)
  }

  function handleOpenLogin() {
    const safeReturnTo =
      currentRoute === 'login' || currentRoute === 'register' ? 'home' : currentRoute
    navigation.navigate('login', { returnTo: safeReturnTo })
    setOpen(false)
  }

  const activeSuggestions = mode === 'trip-suggestion' ? TRIP_SUGGESTIONS : SUPPORT_SUGGESTIONS

  return (
    <div className="ai-chatbot-root">
      {open && (
        <section
          className="ai-chat-window"
          role="dialog"
          aria-modal="false"
          aria-label="Hộp thoại Trợ lý AI BusTrip"
        >
          {/* Messenger-style Top Bar */}
          <header className="ai-chat-header">
            <div className="ai-chat-brand">
              <span className="ai-chat-avatar" aria-hidden="true">
                <JourneyIcon name="bus" />
                <span className="ai-chat-online-dot" />
              </span>
              <div className="ai-chat-title-block">
                <h2 className="ai-chat-title">Trợ lý AI BusTrip</h2>
                <p className="ai-chat-subtitle">
                  Đang trực tuyến
                </p>
              </div>
            </div>
            <div className="ai-chat-header-actions">
              <button
                type="button"
                className="ai-chat-icon-btn"
                title="Bắt đầu cuộc trò chuyện mới"
                aria-label="Làm mới cuộc trò chuyện"
                onClick={handleResetConversation}
              >
                <JourneyIcon name="reset" />
              </button>
              <button
                type="button"
                className="ai-chat-icon-btn"
                title="Thu gọn hộp thoại"
                aria-label="Đóng hộp thoại Trợ lý AI"
                onClick={() => {
                  setEmojiOpen(false)
                  setOpen(false)
                  launcherBtnRef.current?.focus()
                }}
              >
                <JourneyIcon name="close" />
              </button>
            </div>
          </header>

          {/* Mode Switcher Tabs (UC-P11 / UC-P12) */}
          <div className="ai-chat-modes" role="tablist" aria-label="Chế độ Trợ lý AI">
            <button
              type="button"
              role="tab"
              aria-selected={mode === 'trip-suggestion'}
              className={`ai-chat-mode-tab ${mode === 'trip-suggestion' ? 'is-active' : ''}`}
              onClick={() => {
                setMode('trip-suggestion')
                setLocalNotice('')
              }}
            >
              Gợi ý chuyến
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={mode === 'customer-support'}
              className={`ai-chat-mode-tab ${mode === 'customer-support' ? 'is-active' : ''}`}
              onClick={() => {
                setMode('customer-support')
                setLocalNotice('')
              }}
            >
              Hỗ trợ khách hàng
            </button>
          </div>

          {/* Messenger Message Stream */}
          <div
            className="ai-chat-messages"
            role="log"
            aria-live="polite"
            aria-relevant="additions"
          >
            {messages.map(msg => {
              if (msg.sender === 'user') {
                return (
                  <div className="ai-msg-row ai-msg-user" key={msg.id}>
                    <div className="ai-bubble ai-bubble-user">
                      <p className="ai-bubble-text">{msg.text}</p>
                      {msg.refMeta && (
                        <div className="ai-bubble-refs">
                          {msg.refMeta.bookingReference && (
                            <span>Mã đơn: {msg.refMeta.bookingReference}</span>
                          )}
                          {msg.refMeta.tripId && <span>Mã chuyến: {msg.refMeta.tripId}</span>}
                        </div>
                      )}
                      <time className="ai-msg-time">{formatClock(msg.createdAt)}</time>
                    </div>
                  </div>
                )
              }

              if (msg.kind === 'welcome') {
                return (
                  <div className="ai-msg-row ai-msg-ai" key={msg.id}>
                    <span className="ai-mini-avatar" aria-hidden="true">
                      <JourneyIcon name="spark" />
                    </span>
                    <div className="ai-bubble ai-bubble-ai">
                      <p className="ai-bubble-text">{msg.text}</p>
                      <p className="ai-bubble-footnote">
                        Trợ lý chỉ đọc dữ liệu xác minh (không tự giữ ghế hay thanh toán). Không nhập
                        email hoặc số điện thoại.
                      </p>
                      <time className="ai-msg-time">{formatClock(msg.createdAt)}</time>
                    </div>
                  </div>
                )
              }

              if (msg.kind === 'trip-result') {
                const res = msg.response
                return (
                  <div className="ai-msg-row ai-msg-ai" key={msg.id}>
                    <span className="ai-mini-avatar" aria-hidden="true">
                      <JourneyIcon name="spark" />
                    </span>
                    <div className="ai-bubble ai-bubble-ai">
                      <p className="ai-bubble-text">{res.message}</p>

                      {res.status === 'Clarification' && res.understoodCriteria && (
                        <UnderstoodChips understood={res.understoodCriteria} />
                      )}
                      {res.status === 'Success' && res.appliedCriteria && (
                        <CriteriaChips criteria={res.appliedCriteria} />
                      )}

                      {res.status === 'Success' && res.trips.length > 0 && (
                        <div className="ai-chat-trip-list">
                          {res.trips.map(trip => (
                            <article className="ai-chat-trip-card" key={trip.tripId}>
                              <div className="ai-chat-trip-top">
                                <strong>{trip.routeName}</strong>
                                <span className="ai-chat-trip-fare">{money(trip.fareAmountVnd)}</span>
                              </div>
                              <div className="ai-chat-trip-meta">
                                <span>
                                  {formatClock(trip.boardingTime)} → {formatClock(trip.alightingTime)}
                                </span>
                                <span>· {trip.vehicleType}</span>
                              </div>
                              <div className="ai-chat-trip-stops">
                                {trip.fromStopName} → {trip.toStopName}
                              </div>
                              <div className="ai-chat-trip-foot">
                                <small>Đóng bán: {formatVietnamDateTime(trip.bookingClosesAt)}</small>
                                <button
                                  type="button"
                                  className="ai-chat-inline-cta"
                                  onClick={() => handlePickTrip(trip)}
                                >
                                  Xem chi tiết →
                                </button>
                              </div>
                            </article>
                          ))}
                        </div>
                      )}

                      {res.status === 'Success' && res.trips.length === 0 && (
                        <div className="ai-chat-actions-row">
                          <button
                            type="button"
                            className="ai-chat-action-btn"
                            onClick={handleManualSearch}
                          >
                            Tìm chuyến thủ công
                          </button>
                        </div>
                      )}

                      <time className="ai-msg-time">{formatClock(msg.createdAt)}</time>
                    </div>
                  </div>
                )
              }

              if (msg.kind === 'support-result') {
                const res = msg.response
                return (
                  <div className="ai-msg-row ai-msg-ai" key={msg.id}>
                    <span className="ai-mini-avatar" aria-hidden="true">
                      <JourneyIcon name="spark" />
                    </span>
                    <div className="ai-bubble ai-bubble-ai">
                      {res.topicLabel && (
                        <span className="ai-bubble-tag">{res.topicLabel}</span>
                      )}
                      <p className="ai-bubble-text">{res.answer}</p>

                      {res.understoodSummary && (
                        <p className="ai-bubble-footnote">Đã hiểu: {res.understoodSummary}</p>
                      )}
                      {res.contactChannel && (
                        <p className="ai-bubble-contact">Kênh liên hệ: {res.contactChannel}</p>
                      )}
                      {res.publicTripFacts && <CompactTripFacts facts={res.publicTripFacts} />}
                      {res.bookingFacts && <CompactBookingFacts facts={res.bookingFacts} />}

                      {(res.status === 'Fallback' || res.suggestedUseCase === 'UC-P02') &&
                        res.suggestedUseCase && (
                        <div className="ai-chat-actions-row">
                          {res.suggestedUseCase === 'UC-P02' && !session.user && (
                            <button
                              type="button"
                              className="ai-chat-action-btn is-primary"
                              onClick={handleOpenLogin}
                            >
                              Đăng nhập ngay
                            </button>
                          )}
                          {res.status === 'Fallback' &&
                            (res.suggestedUseCase === 'UC-P06' || res.suggestedUseCase === 'UC-P10') && (
                            <button
                              type="button"
                              className="ai-chat-action-btn"
                              onClick={handleOpenMyBookings}
                            >
                              Đặt chỗ của tôi
                            </button>
                          )}
                          {res.status === 'Fallback' &&
                            (res.suggestedUseCase === 'UC-P04' ||
                              res.suggestedUseCase === 'UC-P08' ||
                              res.suggestedUseCase === 'UC-P09') && (
                            <button
                              type="button"
                              className="ai-chat-action-btn"
                              onClick={handleManualSearch}
                            >
                              Tìm chuyến thủ công
                            </button>
                          )}
                        </div>
                      )}

                      <time className="ai-msg-time">{formatClock(msg.createdAt)}</time>
                    </div>
                  </div>
                )
              }

              // Fallback / Error bubble
              const fb = msg.fallback
              return (
                <div className="ai-msg-row ai-msg-ai" key={msg.id}>
                  <span className="ai-mini-avatar is-warn" aria-hidden="true">
                    <JourneyIcon name="alert" />
                  </span>
                  <div className="ai-bubble ai-bubble-error" role="alert">
                    <strong className="ai-bubble-error-title">{fb.title}</strong>
                    <p className="ai-bubble-text">{fb.message}</p>
                    <div className="ai-chat-actions-row">
                      {fb.canRetry && fb.retryPrompt && (
                        <button
                          type="button"
                          className="ai-chat-action-btn"
                          onClick={() => {
                            void sendChatMessage(
                              fb.retryPrompt!,
                              fb.retryMode ?? mode,
                              fb.retryTripId,
                              fb.retryBookingRef,
                            )
                          }}
                        >
                          Thử lại
                        </button>
                      )}
                      {(fb.loginRequired || fb.suggestedUseCase === 'UC-P02') && !session.user && (
                        <button
                          type="button"
                          className="ai-chat-action-btn is-primary"
                          onClick={handleOpenLogin}
                        >
                          Đăng nhập ngay
                        </button>
                      )}
                      {fb.suggestedUseCase === 'UC-P06' ? (
                        <button
                          type="button"
                          className="ai-chat-action-btn"
                          onClick={handleOpenMyBookings}
                        >
                          Đặt chỗ của tôi
                        </button>
                      ) : (
                        <button
                          type="button"
                          className="ai-chat-action-btn"
                          onClick={handleManualSearch}
                        >
                          Tìm chuyến thủ công
                        </button>
                      )}
                    </div>
                    <time className="ai-msg-time">{formatClock(msg.createdAt)}</time>
                  </div>
                </div>
              )
            })}

            {loading && (
              <div className="ai-msg-row ai-msg-ai" role="status" aria-label="Trợ lý AI đang phản hồi">
                <span className="ai-mini-avatar" aria-hidden="true">
                  <JourneyIcon name="spark" />
                </span>
                <div className="ai-bubble ai-bubble-ai ai-typing-bubble">
                  <span className="ai-typing-dots" aria-hidden="true">
                    <i />
                    <i />
                    <i />
                  </span>
                  <span className="ai-typing-label">Đang xử lý…</span>
                </div>
              </div>
            )}
            <div ref={messagesEndRef} />
          </div>

          {/* Quick-reply Suggestion Chips */}
          <div className="ai-chat-suggestions" aria-label="Gợi ý tin nhắn nhanh">
            {activeSuggestions.map(item => (
              <button
                key={item.id}
                type="button"
                className="ai-suggestion-pill"
                disabled={loading}
                onClick={() => {
                  void sendChatMessage(item.text, mode)
                }}
              >
                {item.label}
              </button>
            ))}
          </div>

          {/* Optional Trip / Booking Reference Drawer for Support Mode (UC-P12 A8/A9) */}
          {mode === 'customer-support' && (
            <div className="ai-chat-ref-bar">
              <button
                type="button"
                className="ai-chat-ref-toggle"
                aria-expanded={showRefs}
                onClick={() => setShowRefs(prev => !prev)}
              >
                <span>
                  {showRefs ? 'Ẩn mã đặt chỗ / mã chuyến' : '+ Đính kèm mã đặt chỗ hoặc mã chuyến (tùy chọn)'}
                </span>
                {(bookingRef.trim() || tripIdRef.trim()) && <span className="ai-ref-dot" aria-hidden="true" />}
              </button>
              {showRefs && (
                <div className="ai-chat-ref-fields">
                  <input
                    type="text"
                    className="ai-chat-ref-input"
                    value={bookingRef}
                    onChange={e => setBookingRef(e.target.value)}
                    placeholder="Mã đặt chỗ (VD: BK-...)"
                    aria-label="Mã đặt chỗ tùy chọn"
                    disabled={loading}
                  />
                  <input
                    type="text"
                    className="ai-chat-ref-input"
                    value={tripIdRef}
                    onChange={e => setTripIdRef(e.target.value)}
                    placeholder="Mã chuyến UUID (tùy chọn)"
                    aria-label="Mã chuyến tùy chọn"
                    disabled={loading}
                  />
                </div>
              )}
            </div>
          )}

          {localNotice && (
            <div className="ai-chat-notice" role="alert">
              {localNotice}
            </div>
          )}

          {/* Messenger-style Composer with Emoji Picker Button & Transport Bus Send Button */}
          <form className="ai-chat-composer" onSubmit={handleFormSubmit}>
            {emojiOpen && (
              <div
                ref={emojiPopoverRef}
                className="ai-emoji-popover"
                role="dialog"
                aria-label="Chọn biểu tượng cảm xúc"
              >
                <div className="ai-emoji-grid">
                  {CHAT_EMOJIS.map(emoji => (
                    <button
                      key={emoji.symbol}
                      type="button"
                      className="ai-emoji-item"
                      title={emoji.label}
                      aria-label={`Chèn biểu tượng ${emoji.label}`}
                      onClick={() => handleInsertEmoji(emoji.symbol)}
                    >
                      {emoji.symbol}
                    </button>
                  ))}
                </div>
              </div>
            )}

            <button
              ref={emojiBtnRef}
              type="button"
              className={`ai-emoji-trigger ${emojiOpen ? 'is-active' : ''}`}
              aria-label="Chọn biểu tượng cảm xúc"
              aria-expanded={emojiOpen}
              title="Chọn icon"
              disabled={loading}
              onClick={() => setEmojiOpen(prev => !prev)}
            >
              <EmojiPickerIcon />
            </button>

            <div className="ai-chat-input-wrap">
              <textarea
                ref={inputRef}
                rows={2}
                className="ai-chat-input"
                maxLength={MAX_INPUT_LENGTH}
                value={inputValue}
                onChange={e => {
                  setInputForMode(mode, e.target.value)
                  if (localNotice) setLocalNotice('')
                }}
                onKeyDown={handleTextareaKeyDown}
                placeholder={
                  mode === 'trip-suggestion'
                    ? 'Nhắn hành trình muốn đi (VD: Miền Đông đi Đà Lạt ngày mai)…'
                    : 'Nhập câu hỏi về chính sách hoặc đặt chỗ…'
                }
                aria-label={
                  mode === 'trip-suggestion'
                    ? 'Nhập tin nhắn gợi ý chuyến xe'
                    : 'Nhập tin nhắn hỗ trợ khách hàng'
                }
                disabled={loading}
              />
            </div>

            <button
              type="submit"
              className="ai-send-bus-btn"
              aria-label="Gửi tin nhắn"
              title="Gửi tin nhắn"
              disabled={loading || inputValue.trim().length === 0}
            >
              <TransportBusSendIcon />
            </button>
          </form>

          <div className="ai-chat-footer-meta">
            <div className="ai-notice-wrap">
              <button
                ref={noticeBtnRef}
                type="button"
                className={`ai-notice-trigger ${noticeOpen ? 'is-active' : ''}`}
                aria-haspopup="dialog"
                aria-expanded={noticeOpen}
                aria-controls="ai-usage-notice-popover"
                onClick={() => {
                  setNoticeOpen(prev => !prev)
                  setEmojiOpen(false)
                }}
              >
                <WarningTriangleIcon />
                <span>Lưu ý</span>
              </button>

              {noticeOpen && (
                <div
                  id="ai-usage-notice-popover"
                  ref={noticePopoverRef}
                  className="ai-notice-popover"
                  role="dialog"
                  aria-label="Lưu ý khi sử dụng Trợ lý AI"
                >
                  <div className="ai-notice-popover-head">
                    <div className="ai-notice-popover-title">
                      <WarningTriangleIcon />
                      <strong>Lưu ý khi sử dụng Trợ lý AI</strong>
                    </div>
                    <button
                      type="button"
                      className="ai-notice-close"
                      aria-label="Đóng thông báo lưu ý"
                      onClick={() => setNoticeOpen(false)}
                    >
                      <JourneyIcon name="close" />
                    </button>
                  </div>
                  <ul className="ai-notice-list">
                    {AI_USAGE_NOTICES.map(item => (
                      <li key={item.title}>
                        <strong>{item.title}:</strong> {item.detail}
                      </li>
                    ))}
                  </ul>
                </div>
              )}
            </div>
            <span>
              {inputValue.trim().length}/{MAX_INPUT_LENGTH}
            </span>
          </div>
        </section>
      )}

      {/* Floating Chatbot Launcher Button */}
      <button
        ref={launcherBtnRef}
        type="button"
        className={`ai-chat-fab ${open ? 'is-open' : ''}`}
        aria-label={open ? 'Đóng Trợ lý AI' : 'Mở Trợ lý AI'}
        aria-expanded={open}
        title="Trợ lý AI BusTrip"
        onClick={() => {
          setOpen(prev => !prev)
          setEmojiOpen(false)
          setNoticeOpen(false)
        }}
      >
        <span className="ai-chat-fab-icon" aria-hidden="true">
          {open ? <JourneyIcon name="close" /> : <ChatbotLauncherIcon />}
        </span>
        {!open && <span className="ai-chat-fab-badge" aria-hidden="true" />}
      </button>
    </div>
  )
}
