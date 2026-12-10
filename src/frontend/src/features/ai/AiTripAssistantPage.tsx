import { useRef, useState, type FormEvent } from 'react'
import { aiApi } from '../../shared/api/ai'
import type {
  AppliedCriteria,
  RecommendedTrip,
  TripRecommendationResponse,
  UnderstoodCriteria,
} from '../../shared/api/aiTypes'
import { ApiClientError, isAbortError } from '../../shared/api/httpClient'
import type { TripSearchItem } from '../../shared/api/journeyTypes'
import { JourneyIcon } from '../journey/JourneyIcon'
import './ai.css'

const MAX_INPUT_LENGTH = 500
const ZONE = 'Asia/Ho_Chi_Minh'

const EXAMPLE_PROMPTS = [
  'Tìm xe từ Demo Stop A đi Demo Stop B ngày 20/11/2026',
  'Tìm xe buổi sáng dưới 200k từ Demo Stop A đến Demo Stop B ngày 20/11/2026',
  'Gợi ý chuyến xe ghế ngồi từ Demo Stop A đi Demo Stop C ngày 20/11/2026',
]

const money = (amount: number) => `${new Intl.NumberFormat('vi-VN').format(amount)}đ`
const formatTime = (iso: string) =>
  new Intl.DateTimeFormat('vi-VN', {
    timeZone: ZONE,
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }).format(new Date(iso))
const formatFullTime = (iso: string) =>
  new Intl.DateTimeFormat('vi-VN', {
    timeZone: ZONE,
    dateStyle: 'short',
    timeStyle: 'medium',
  }).format(new Date(iso))

function toTripSearchItem(trip: RecommendedTrip): TripSearchItem {
  return {
    tripId: trip.tripId,
    route: { id: trip.tripId, name: trip.routeName },
    fromStop: { id: trip.fromStopId, name: trip.fromStopName },
    toStop: { id: trip.toStopId, name: trip.toStopName },
    boardingTime: trip.boardingTime,
    alightingTime: trip.alightingTime,
    vehicleType: trip.vehicleType,
    fareAmountVnd: trip.fareAmountVnd,
    bookingClosesAt: trip.bookingClosesAt,
  }
}

type AiFallbackView = {
  title: string
  message: string
  canRetry: boolean
  retryAfterSeconds: number | null
}

function describeAiError(error: unknown): AiFallbackView {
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
        retryAfterSeconds: null,
      }
    }
    if (error.status === 400) {
      return {
        title: 'Yêu cầu chưa hợp lệ',
        message: error.body?.message ?? 'Vui lòng nhập mô tả hành trình bằng tiếng Việt.',
        canRetry: false,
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
        retryAfterSeconds: null,
      }
    }
    if (error.kind === 'network') {
      return {
        title: 'Không thể kết nối máy chủ',
        message: 'Hãy kiểm tra kết nối mạng và thử lại hoặc dùng tìm chuyến thủ công.',
        canRetry: true,
        retryAfterSeconds: null,
      }
    }
  }
  return {
    title: 'Không thể tạo gợi ý chuyến lúc này',
    message: 'Đã xảy ra lỗi ngoài dự kiến. Vui lòng thử lại hoặc chuyển sang tìm chuyến thủ công.',
    canRetry: true,
    retryAfterSeconds: null,
  }
}

function CriteriaBadges({ criteria }: { criteria: AppliedCriteria }) {
  return (
    <div className="ai-criteria-strip" aria-label="Tiêu chí đã áp dụng">
      <span className="ai-criteria-badge">
        <b>Điểm đón:</b> {criteria.fromStopName}
      </span>
      <span className="ai-criteria-badge">
        <b>Điểm trả:</b> {criteria.toStopName}
      </span>
      <span className="ai-criteria-badge">
        <b>Ngày đi:</b> {criteria.boardingDate}
      </span>
      {(criteria.earliestBoardingTime || criteria.latestBoardingTime) && (
        <span className="ai-criteria-badge">
          <b>Khung giờ:</b> {criteria.earliestBoardingTime ?? '00:00'} –{' '}
          {criteria.latestBoardingTime ?? '23:59'}
        </span>
      )}
      {criteria.maxFareAmountVnd !== null && (
        <span className="ai-criteria-badge">
          <b>Ngân sách tối đa:</b> {money(criteria.maxFareAmountVnd)}
        </span>
      )}
      {criteria.vehicleType && (
        <span className="ai-criteria-badge">
          <b>Loại xe:</b> {criteria.vehicleType}
        </span>
      )}
    </div>
  )
}

function UnderstoodBadges({ understood }: { understood: UnderstoodCriteria }) {
  const items: Array<{ label: string; value: string }> = []
  if (understood.fromStopName) items.push({ label: 'Điểm đón', value: understood.fromStopName })
  if (understood.toStopName) items.push({ label: 'Điểm trả', value: understood.toStopName })
  if (understood.boardingDate) items.push({ label: 'Ngày đi', value: understood.boardingDate })
  if (understood.earliestBoardingTime || understood.latestBoardingTime) {
    items.push({
      label: 'Khung giờ',
      value: `${understood.earliestBoardingTime ?? '...'} – ${understood.latestBoardingTime ?? '...'}`,
    })
  }
  if (understood.maxFareAmountVnd !== null) {
    items.push({ label: 'Ngân sách tối đa', value: money(understood.maxFareAmountVnd) })
  }
  if (understood.vehicleType) items.push({ label: 'Loại xe', value: understood.vehicleType })

  if (items.length === 0) return null
  return (
    <div>
      <small>Hệ thống đã hiểu:</small>
      <div className="ai-criteria-strip">
        {items.map(item => (
          <span className="ai-criteria-badge" key={item.label}>
            <b>{item.label}:</b> {item.value}
          </span>
        ))}
      </div>
    </div>
  )
}

export function AiTripAssistantPage({
  onSelectTrip,
  onOpenManualSearch,
}: {
  onSelectTrip: (trip: TripSearchItem) => void
  onOpenManualSearch: () => void
}) {
  const [prompt, setPrompt] = useState('')
  const [loading, setLoading] = useState(false)
  const [result, setResult] = useState<TripRecommendationResponse | null>(null)
  const [errorView, setErrorView] = useState<AiFallbackView | null>(null)
  const [localNotice, setLocalNotice] = useState('')
  const abortRef = useRef<AbortController | null>(null)

  async function runRecommendation(messageToSend: string) {
    const trimmed = messageToSend.trim()
    if (!trimmed) {
      setLocalNotice('Vui lòng nhập mô tả hành trình bằng tiếng Việt trước khi gửi.')
      return
    }
    if (trimmed.length > MAX_INPUT_LENGTH) {
      setLocalNotice(`Mô tả hành trình tối đa ${MAX_INPUT_LENGTH} ký tự.`)
      return
    }

    abortRef.current?.abort()
    const controller = new AbortController()
    abortRef.current = controller

    setLocalNotice('')
    setErrorView(null)
    setLoading(true)
    try {
      const response = await aiApi.recommendTrips(trimmed, controller.signal)
      setResult(response)
    } catch (error) {
      if (isAbortError(error)) return
      setResult(null)
      setErrorView(describeAiError(error))
    } finally {
      if (abortRef.current === controller) {
        setLoading(false)
      }
    }
  }

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    void runRecommendation(prompt)
  }

  return (
    <section className="page-section ai-assistant-section">
      <button type="button" className="back-link" onClick={onOpenManualSearch}>
        ← Quay lại tìm chuyến thủ công
      </button>

      <div className="ai-header">
        <div>
          <span className="section-kicker">UC-P11 · TRỢ LÝ GỢI Ý CHUYẾN AI</span>
          <h1>Gợi ý chuyến xe bằng ngôn ngữ tự nhiên</h1>
          <p>
            Mô tả điểm đón, điểm trả, ngày đi, khung giờ, ngân sách hoặc loại xe bằng tiếng Việt.
            Hệ thống xác minh tiêu chí và chỉ hiển thị tối đa 5 chuyến xe có thật cùng giá chặng hiện hành.
          </p>
        </div>
        <button type="button" className="outline-button" onClick={onOpenManualSearch}>
          Mở tìm chuyến thủ công (UC-P04)
        </button>
      </div>

      <form className="panel ai-form-panel" onSubmit={handleSubmit}>
        <div className="ai-textarea-wrap">
          <label htmlFor="ai-trip-prompt">Mô tả hành trình của bạn (tiếng Việt)</label>
          <textarea
            id="ai-trip-prompt"
            className="ai-textarea"
            maxLength={MAX_INPUT_LENGTH}
            value={prompt}
            onChange={e => setPrompt(e.target.value)}
            placeholder="Ví dụ: Tìm xe giường nằm từ Bến xe Miền Đông đi Đà Lạt ngày 20/11/2026 buổi sáng dưới 350k"
            disabled={loading}
          />
        </div>

        <div className="ai-examples">
          <span className="ai-examples-label">Gợi ý nhanh:</span>
          {EXAMPLE_PROMPTS.map(example => (
            <button
              key={example}
              type="button"
              className="ai-chip"
              disabled={loading}
              onClick={() => {
                setPrompt(example)
                setLocalNotice('')
              }}
            >
              {example}
            </button>
          ))}
        </div>

        <div className="ai-form-footer">
          <span className="ai-char-count">
            {prompt.trim().length}/{MAX_INPUT_LENGTH} ký tự
          </span>
          <div className="ai-actions">
            <button type="submit" className="primary-button" disabled={loading}>
              <JourneyIcon name="search" />
              {loading ? 'Đang phân tích & tìm chuyến…' : 'Gợi ý chuyến'}
            </button>
          </div>
        </div>

        <p className="ai-scope-note">
          Lưu ý: Trợ lý AI chỉ hỗ trợ gợi ý chuyến (không giữ ghế, không đặt vé tự động). Không nhập
          email, số điện thoại hoặc thông tin cá nhân vào ô mô tả.
        </p>

        {localNotice && (
          <p className="form-notice" role="alert">
            {localNotice}
          </p>
        )}
      </form>

      {loading && (
        <div className="empty-state loading-state" role="status">
          <h2>Đang diễn giải tiêu chí và xác minh chuyến xe</h2>
          <p>Đang kiểm tra dữ liệu vận hành hiện hành (tối đa 10 giây)…</p>
        </div>
      )}

      {!loading && errorView && (
        <div className="empty-state error-state" role="alert">
          <span>!</span>
          <h2>{errorView.title}</h2>
          <p>{errorView.message}</p>
          <div className="error-actions">
            {errorView.canRetry && (
              <button
                type="button"
                className="outline-button"
                onClick={() => {
                  void runRecommendation(prompt)
                }}
              >
                Thử lại
              </button>
            )}
            <button type="button" className="primary-button" onClick={onOpenManualSearch}>
              Mở tìm chuyến thủ công (UC-P04)
            </button>
          </div>
        </div>
      )}

      {!loading && result && result.status === 'Clarification' && (
        <div className="panel ai-clarification-panel" role="status">
          <span className="section-kicker">CẦN LÀM RÕ TIÊU CHÍ</span>
          <h2>
            {result.reason === 'ACTION_NOT_ALLOWED'
              ? 'Yêu cầu nằm ngoài phạm vi trợ lý gợi ý chuyến'
              : result.reason === 'UNSUPPORTED_LANGUAGE'
                ? 'Chỉ hỗ trợ yêu cầu bằng tiếng Việt'
                : 'Cần bổ sung hoặc điều chỉnh tiêu chí tìm chuyến'}
          </h2>
          <p>{result.message}</p>
          {result.understoodCriteria && <UnderstoodBadges understood={result.understoodCriteria} />}
          <div className="ai-actions">
            <button type="button" className="outline-button" onClick={onOpenManualSearch}>
              Chuyển sang tìm chuyến thủ công (UC-P04)
            </button>
          </div>
        </div>
      )}

      {!loading && result && result.status === 'Success' && (
        <div className="ai-results-list">
          <div className="panel">
            <span className="section-kicker">KẾT QUẢ XÁC MINH TỪ HỆ THỐNG</span>
            <p role="status">{result.message}</p>
            {result.appliedCriteria && <CriteriaBadges criteria={result.appliedCriteria} />}
          </div>

          {result.trips.length === 0 ? (
            <div className="empty-state">
              <h2>Không có chuyến phù hợp</h2>
              <p>
                Không có chuyến xe thật nào thỏa mãn tiêu chí đã xác minh. Hệ thống không tự tạo chuyến thay thế.
              </p>
              <div className="error-actions">
                <button type="button" className="primary-button" onClick={onOpenManualSearch}>
                  Mở tìm chuyến thủ công (UC-P04)
                </button>
              </div>
            </div>
          ) : (
            result.trips.map(trip => (
              <article className="trip-card" key={trip.tripId}>
                <div className="trip-top">
                  <span className="operator-logo">
                    <JourneyIcon name="bus" />
                  </span>
                  <div>
                    <b>{trip.routeName}</b>
                    <small>{trip.vehicleType}</small>
                  </div>
                  <span className="seat-count">Chuyến thật · Xem ghế ở bước sau</span>
                </div>
                <div className="trip-timing">
                  <div>
                    <b>{formatTime(trip.boardingTime)}</b>
                    <small>{trip.fromStopName}</small>
                    <small>{formatFullTime(trip.boardingTime)}</small>
                  </div>
                  <div className="duration">
                    <span>Giờ lên / xuống</span>
                    <div />
                  </div>
                  <div className="timing-end">
                    <b>{formatTime(trip.alightingTime)}</b>
                    <small>{trip.toStopName}</small>
                    <small>{formatFullTime(trip.alightingTime)}</small>
                  </div>
                  <div className="trip-price">
                    <b>{money(trip.fareAmountVnd)}</b>
                    <small>giá chặng xác minh</small>
                  </div>
                </div>
                <div className="trip-bottom">
                  <span>Đóng bán: {formatFullTime(trip.bookingClosesAt)}</span>
                  <button
                    type="button"
                    className="primary-button"
                    onClick={() => onSelectTrip(toTripSearchItem(trip))}
                  >
                    Xem chi tiết <span>→</span>
                  </button>
                </div>
              </article>
            ))
          )}
        </div>
      )}
    </section>
  )
}
