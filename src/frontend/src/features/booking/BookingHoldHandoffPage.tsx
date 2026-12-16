import { useEffect, useState } from 'react'
import { bookingHandoffApi, classifyHoldError } from '../../shared/booking/bookingHandoffApi'
import { useBookingDraft } from '../../shared/booking/bookingDraftContext'
import {
  MAX_BOOKING_SEATS,
  type BookingPreviewResponse,
  type BookingConfirmRequest,
  type HoldErrorCategory,
} from '../../shared/booking/bookingHandoffTypes'
import { useNavigation } from '../../shared/navigation/navigationContext'
import { useSession } from '../../shared/session/sessionContext'

const zone = 'Asia/Ho_Chi_Minh'
const money = (amount: number | null) =>
  amount === null ? 'Chưa có giá' : `${new Intl.NumberFormat('vi-VN').format(amount)}đ`
const fullTime = (iso: string | null) =>
  iso === null
    ? 'Chưa có giờ'
    : new Intl.DateTimeFormat('vi-VN', {
        timeZone: zone,
        dateStyle: 'short',
        timeStyle: 'medium',
      }).format(new Date(iso))

type HoldErrorState = {
  category: HoldErrorCategory
  title: string
  message: string
}

export function BookingHoldHandoffPage({ onReturnToSeats }: { onReturnToSeats: () => void }) {
  const session = useSession()
  const navigation = useNavigation()
  const { draft, lastBooking, updateTravellerName, removeSeat, keyFor, clearDraft, setLastBooking } =
    useBookingDraft()

  const [now, setNow] = useState(Date.now)
  useEffect(() => {
    if (lastBooking?.status !== 'Pending') return
    const timer = window.setInterval(() => setNow(Date.now()), 1000)
    return () => window.clearInterval(timer)
  }, [lastBooking])

  const [preview, setPreview] = useState<BookingPreviewResponse | null>(null)
  const [busy, setBusy] = useState<'idle' | 'preview' | 'confirm'>('idle')
  const [errorState, setErrorState] = useState<HoldErrorState | null>(null)

  // Default the first seat's travellerName to the logged-in Passenger's fullName if empty.
  useEffect(() => {
    if (!draft || !session.user) return
    const first = draft.seats[0]
    if (first && !first.travellerName.trim()) {
      updateTravellerName(first.physicalSeatId, session.user.fullName)
    }
  }, [draft, session.user, updateTravellerName])

  if (lastBooking) {
    return (
      <section className="page-section">
        <div className="panel handoff-card" role="status">
          <span className="section-kicker">GIỮ GHẾ THÀNH CÔNG · P08</span>
          <h1>Mã đặt chỗ: {lastBooking.bookingReference}</h1>
          <div className="fare-line">
            <span>Trạng thái</span>
            <b>{lastBooking.status}</b>
          </div>
          <div className="fare-line">
            <span>Tổng tiền</span>
            <b>{money(lastBooking.totalAmountVnd)}</b>
          </div>
          <div className="fare-line">
            <span>Giữ ghế đến</span>
            <b>{fullTime(lastBooking.expiresAt)}</b>
          </div>
          <p className="read-only-note">
            Hạn giữ 10 phút tính từ lúc tạo thành công; tải lại không kéo dài hạn. Bước thanh toán
            tiếp theo thuộc luồng P09 (VNPay Sandbox).
          </p>
          <div className="error-actions">
            <button
              type="button"
              className="primary-button"
              disabled={lastBooking.status !== 'Pending' || now >= Date.parse(lastBooking.expiresAt)}
              onClick={() => navigation.navigate('payment')}
            >
              Chuyển sang thanh toán (P09) →
            </button>
            <button
              type="button"
              className="outline-button"
              onClick={() => {
                setLastBooking(null)
                navigation.navigate('home')
              }}
            >
              Về trang tìm chuyến
            </button>
          </div>
        </div>
      </section>
    )
  }

  if (!draft || draft.seats.length === 0) {
    return (
      <section className="page-section">
        <div className="empty-state">
          <h2>Chưa có ghế nào được chọn</h2>
          <p>Hãy chọn chuyến và 1–{MAX_BOOKING_SEATS} ghế trống từ màn hình tình trạng ghế trước.</p>
          <div className="error-actions">
            <button type="button" className="primary-button" onClick={onReturnToSeats}>
              Quay lại sơ đồ ghế
            </button>
            <button
              type="button"
              className="outline-button"
              onClick={() => navigation.navigate('home')}
            >
              Tìm chuyến mới
            </button>
          </div>
        </div>
      </section>
    )
  }

  function validateLocal(): string | null {
    if (!draft) return 'Chưa có thông tin chuyến.'
    if (draft.seats.length < 1 || draft.seats.length > MAX_BOOKING_SEATS) {
      return `Mỗi lần giữ ghế chỉ chọn từ 1 đến ${MAX_BOOKING_SEATS} ghế.`
    }
    const missing = draft.seats.find(s => !s.travellerName.trim())
    if (missing) {
      return `Vui lòng nhập tên hành khách cho ghế ${missing.label}.`
    }
    return null
  }

  async function handlePreview() {
    if (!draft) return
    const validationError = validateLocal()
    if (validationError) {
      setErrorState({
        category: 'validation',
        title: 'Thiếu thông tin hành khách',
        message: validationError,
      })
      return
    }

    setBusy('preview')
    setErrorState(null)
    try {
      const result = await bookingHandoffApi.previewBooking({
        tripId: draft.tripId,
        fromStopId: draft.fromStopId,
        toStopId: draft.toStopId,
        seats: draft.seats.map(s => ({
          physicalSeatId: s.physicalSeatId,
          travellerName: s.travellerName.trim(),
        })),
      })
      setPreview(result)
    } catch (error) {
      setPreview(null)
      setErrorState(classifyHoldError(error))
    } finally {
      setBusy('idle')
    }
  }

  async function handleConfirm() {
    if (!draft || !preview) return
    setBusy('confirm')
    setErrorState(null)
    try {
      const request: BookingConfirmRequest = {
        tripId: draft.tripId,
        fromStopId: draft.fromStopId,
        toStopId: draft.toStopId,
        seats: draft.seats.map(s => ({
          physicalSeatId: s.physicalSeatId,
          travellerName: s.travellerName.trim(),
        })),
        expectedTotalAmountVnd: preview.totalAmountVnd,
      }
      const created = await bookingHandoffApi.confirmBooking(request, keyFor(request))
      setLastBooking(created)
      clearDraft()
    } catch (error) {
      const classified = classifyHoldError(error)
      setErrorState(classified)
      if (classified.category === 'price_changed') {
        setPreview(null)
      }
    } finally {
      setBusy('idle')
    }
  }

  return (
    <section className="page-section">
      <button type="button" className="back-link" onClick={onReturnToSeats}>
        ← Quay lại chọn ghế
      </button>
      <div className="detail-heading">
        <div>
          <span className="section-kicker">XEM LẠI & GIỮ GHẾ · P08</span>
          <h1>{draft.routeName}</h1>
          <p>
            {draft.fromStopName} → {draft.toStopName}
          </p>
        </div>
        <span className="status-pill">{draft.seats.length} ghế đã chọn</span>
      </div>

      {errorState && (
        <div className="empty-state error-state" role="alert">
          <span>!</span>
          <h2>{errorState.title}</h2>
          <p>{errorState.message}</p>
          <div className="error-actions">
            {errorState.category === 'unauthenticated' && (
              <button
                type="button"
                className="primary-button"
                onClick={() => navigation.navigate('login', { returnTo: 'booking-hold' })}
              >
                Đăng nhập lại
              </button>
            )}
            {errorState.category === 'price_changed' && (
              <button type="button" className="primary-button" onClick={() => void handlePreview()}>
                Xem lại giá mới
              </button>
            )}
            {errorState.category === 'seat_conflict' && (
              <button type="button" className="primary-button" onClick={onReturnToSeats}>
                Quay lại chọn ghế khác
              </button>
            )}
            {errorState.category === 'trip_not_bookable' && (
              <button
                type="button"
                className="outline-button"
                onClick={() => navigation.navigate('results')}
              >
                Chọn chuyến khác
              </button>
            )}
          </div>
        </div>
      )}

      <div className="detail-grid">
        <div className="detail-main">
          <article className="panel">
            <h2>Danh sách ghế & hành khách ({draft.seats.length}/{MAX_BOOKING_SEATS})</h2>
            <div className="handoff-seat-list">
              {draft.seats.map(seat => (
                <div className="handoff-seat-row" key={seat.physicalSeatId}>
                  <div className="field">
                    <label htmlFor={`traveller-${seat.physicalSeatId}`}>
                      Hành khách ghế {seat.label} (Tầng {seat.deck + 1})
                    </label>
                    <input
                      id={`traveller-${seat.physicalSeatId}`}
                      type="text"
                      value={seat.travellerName}
                      onChange={e => {
                        setPreview(null)
                        updateTravellerName(seat.physicalSeatId, e.target.value)
                      }}
                      disabled={busy !== 'idle'}
                      placeholder="Nhập họ tên hành khách"
                    />
                  </div>
                  <button
                    type="button"
                    className="outline-button"
                    disabled={busy !== 'idle'}
                    onClick={() => {
                      setPreview(null)
                      removeSeat(seat.physicalSeatId)
                    }}
                  >
                    Bỏ ghế
                  </button>
                </div>
              ))}
            </div>
          </article>

          {preview && (
            <article className="panel" aria-label="Thông tin xem lại từ máy chủ">
              <span className="section-kicker">ĐÃ XÁC MINH TỪ MÁY CHỦ</span>
              <h2>Tóm tắt trước khi giữ ghế</h2>
              <div className="fare-line">
                <span>Người liên hệ</span>
                <b>{preview.contactFullName}</b>
              </div>
              <div className="fare-line">
                <span>Giờ lên / xuống</span>
                <b>
                  {fullTime(preview.boardingTime)} – {fullTime(preview.alightingTime)}
                </b>
              </div>
              {preview.seats.map(seat => (
                <div className="fare-line" key={seat.physicalSeatId}>
                  <span>
                    Ghế {seat.label} · {seat.travellerName}
                  </span>
                  <b>{money(seat.fareAmountVnd)}</b>
                </div>
              ))}
              <div className="fare-divider" />
              <div className="fare-line">
                <span>Tổng tiền (VND)</span>
                <b>{money(preview.totalAmountVnd)}</b>
              </div>
            </article>
          )}
        </div>

        <aside className="panel fare-panel">
          <span className="section-kicker">BƯỚC GIỮ GHẾ HAI BƯỚC</span>
          <h2>
            {preview
              ? money(preview.totalAmountVnd)
              : draft.farePerSeatVnd !== null
                ? money(draft.farePerSeatVnd * draft.seats.length)
                : 'Chưa có giá'}
          </h2>
          <p className="read-only-note">
            Bước 1 gọi <code>POST /api/v1/bookings/preview</code> để máy chủ xác minh ghế và tính
            giá (chưa giữ chỗ). Bước 2 gọi <code>POST /api/v1/bookings</code> kèm{' '}
            <code>expectedTotalAmountVnd</code> để tạo giữ ghế 10 phút.
          </p>
          <div className="fare-divider" />
          <div className="fare-line">
            <span>Đóng bán</span>
            <b>{fullTime(draft.bookingClosesAt)}</b>
          </div>
          {!preview ? (
            <button
              type="button"
              className="primary-button full-button"
              disabled={busy !== 'idle'}
              onClick={() => void handlePreview()}
            >
              {busy === 'preview' ? 'Đang kiểm tra…' : 'Xem lại & tính giá →'}
            </button>
          ) : (
            <button
              type="button"
              className="primary-button full-button"
              disabled={busy !== 'idle'}
              onClick={() => void handleConfirm()}
            >
              {busy === 'confirm' ? 'Đang xác nhận giữ ghế…' : 'Xác nhận giữ ghế (10 phút) →'}
            </button>
          )}
        </aside>
      </div>
    </section>
  )
}
