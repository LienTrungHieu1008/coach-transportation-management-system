import { useEffect, useState, type FormEvent } from 'react'
import { apiRequest } from '../../shared/api/httpClient'
import { adminApi, type Route } from './adminApi'
import './admin.css'

const base = '/api/v1/admin/bookings'
const money = new Intl.NumberFormat('vi-VN', { style: 'currency', currency: 'VND' })
const dateTime = new Intl.DateTimeFormat('vi-VN', {
  dateStyle: 'short', timeStyle: 'short', timeZone: 'Asia/Ho_Chi_Minh',
})
const bookingStatuses = ['Pending', 'Confirmed', 'Expired', 'Cancelled']
const paymentStatuses = ['Pending', 'Unknown', 'Succeeded', 'Failed', 'Cancelled']
const labels: Record<string, string> = {
  Unknown: 'Chưa xác định', Pending: 'Đang chờ', Confirmed: 'Đã xác nhận', Expired: 'Hết hạn', Cancelled: 'Đã hủy',
  Succeeded: 'Thành công', Failed: 'Thất bại', Valid: 'Hợp lệ', CheckedIn: 'Đã check-in',
  ReviewRequired: 'Cần đối soát', Resolved: 'Đã xử lý', Completed: 'Đã hoàn',
}

function statusBadgeTone(status: string): string {
  switch (status) {
    case 'Confirmed':
    case 'Succeeded':
    case 'Valid':
    case 'Completed':
    case 'Resolved':
      return 'is-success'
    case 'Pending':
    case 'ReviewRequired':
      return 'is-warning'
    case 'Cancelled':
    case 'Failed':
    case 'Expired':
      return 'is-danger'
    case 'CheckedIn':
      return 'is-info'
    default:
      return 'is-neutral'
  }
}
type Booking = {
  bookingId: string; reference: string; status: string; tripId: string
  routeName?: string; fromStopId: string; toStopId: string; fromStopName?: string; toStopName?: string
  contactName: string | null; contactEmail: string | null; contactPhone: string | null
  boardingTime: string | null; alightingTime: string | null; totalAmountVnd: number
}
type Overview = {
  bookingCount: number; ticketCounts: { valid: number; checkedIn: number; cancelled: number }
  verifiedPaymentAmountVnd: number; transactionsRequiringReconciliation: number
  pendingRefundAmountVnd: number; completedRefundAmountVnd: number; netCollectedAmountVnd: number
}
type Page = { items: Booking[]; hasNext: boolean }
type Detail = {
  booking: Booking
  seats: { physicalSeatId: string; seatLabel: string | null; travellerName: string; fareAmountVnd: number
    ticketCode: string | null; ticketStatus: string | null }[]
  payments: { reference: string; status: string; attemptAmountVnd: number; transactionId: string | null
    verifiedAmountVnd: number | null; paidAt: string | null; verifiedAt: string | null }[]
  reconciliation: { reference: string; status: string; reason: string; transactionId: string | null
    affectedAmountVnd: number | null }[]
  refunds: { status: string; reason: string; requestedAmountVnd: number; completedAmountVnd: number; transactionId: string }[]
}

function message(error: unknown) {
  return error instanceof Error ? error.message : 'Không thể tải dữ liệu đặt chỗ.'
}

function journey(booking: Booking) {
  return [booking.fromStopName ?? booking.fromStopId, booking.toStopName ?? booking.toStopId].join(' → ')
}

export function AdminBookingPage() {
  const [overview, setOverview] = useState<Overview>()
  const [overviewError, setOverviewError] = useState('')
  const [routes, setRoutes] = useState<Route[]>([])
  const [routeError, setRouteError] = useState('')
  const [selection, setSelection] = useState({ filters: '', page: 0 })
  const [result, setResult] = useState<Page>()
  const [listError, setListError] = useState('')
  const [detailId, setDetailId] = useState<string>()
  const [detail, setDetail] = useState<Detail>()
  const [detailError, setDetailError] = useState('')

  useEffect(() => {
    const controller = new AbortController()
    apiRequest<Overview>(base + '/overview', { signal: controller.signal })
      .then(setOverview).catch(error => { if (!controller.signal.aborted) setOverviewError(message(error)) })
    void adminApi.routes().then(value => {
      if (!controller.signal.aborted) setRoutes(value)
    }).catch(error => { if (!controller.signal.aborted) setRouteError(message(error)) })
    return () => controller.abort()
  }, [])

  useEffect(() => {
    const controller = new AbortController()
    const query = new URLSearchParams(selection.filters)
    query.set('page', String(selection.page))
    apiRequest<Page>(base + '?' + query, { signal: controller.signal })
      .then(setResult).catch(error => { if (!controller.signal.aborted) setListError(message(error)) })
    return () => controller.abort()
  }, [selection])

  useEffect(() => {
    if (!detailId) return
    const controller = new AbortController()
    apiRequest<Detail>(base + '/' + encodeURIComponent(detailId), { signal: controller.signal })
      .then(setDetail).catch(error => { if (!controller.signal.aborted) setDetailError(message(error)) })
    return () => controller.abort()
  }, [detailId])

  function load(filters: string, page: number) {
    setResult(undefined)
    setListError('')
    setSelection({ filters, page })
  }

  function search(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const params = new URLSearchParams()
    new FormData(event.currentTarget).forEach((raw, name) => {
      if (typeof raw === 'string' && raw.trim()) params.set(name, raw.trim())
    })
    load(params.toString(), 0)
  }

  return (
    <section className="admin-shell" aria-label="Quản lý đặt chỗ">
      <header className="adm-header">
        <div className="adm-header-copy">
          <h1>Quản lý đặt chỗ</h1>
          <p className="adm-subtitle">
            Theo dõi tổng quan số lượng vé, thanh toán đã xác minh, đối soát và tra cứu chi tiết từng mã đặt chỗ.
          </p>
        </div>
      </header>

      <section className="adm-card" aria-labelledby="booking-overview-heading">
        <div className="adm-card-head">
          <h2 id="booking-overview-heading">Tổng quan</h2>
        </div>
        <div className="adm-card-body">
          {overviewError && <p role="alert" className="adm-alert">{overviewError}</p>}
          {!overview && !overviewError && <p role="status" className="adm-hint">Đang tải tổng quan…</p>}
          {overview && (
            <dl className="adm-kpi-grid">
              <div className="adm-kpi-card is-accent">
                <dt className="adm-kpi-label">Đặt chỗ</dt>
                <dd className="adm-kpi-value">{overview.bookingCount}</dd>
              </div>
              <div className="adm-kpi-card is-success">
                <dt className="adm-kpi-label">Vé hợp lệ</dt>
                <dd className="adm-kpi-value">{overview.ticketCounts.valid}</dd>
              </div>
              <div className="adm-kpi-card is-info">
                <dt className="adm-kpi-label">Vé đã check-in</dt>
                <dd className="adm-kpi-value">{overview.ticketCounts.checkedIn}</dd>
              </div>
              <div className="adm-kpi-card is-danger-soft">
                <dt className="adm-kpi-label">Vé đã hủy</dt>
                <dd className="adm-kpi-value">{overview.ticketCounts.cancelled}</dd>
              </div>
              <div className="adm-kpi-card is-accent">
                <dt className="adm-kpi-label">Tiền thanh toán đã xác minh</dt>
                <dd className="adm-kpi-value">{money.format(overview.verifiedPaymentAmountVnd)}</dd>
              </div>
              <div className="adm-kpi-card is-warning">
                <dt className="adm-kpi-label">Tiền chờ hoàn</dt>
                <dd className="adm-kpi-value">{money.format(overview.pendingRefundAmountVnd)}</dd>
              </div>
              <div className="adm-kpi-card">
                <dt className="adm-kpi-label">Tiền đã hoàn</dt>
                <dd className="adm-kpi-value">{money.format(overview.completedRefundAmountVnd)}</dd>
              </div>
              <div className="adm-kpi-card is-accent">
                <dt className="adm-kpi-label">Tiền thu ròng sau hoàn</dt>
                <dd className="adm-kpi-value">{money.format(overview.netCollectedAmountVnd)}</dd>
              </div>
              <div className={`adm-kpi-card ${overview.transactionsRequiringReconciliation > 0 ? 'is-warning' : ''}`}>
                <dt className="adm-kpi-label">Giao dịch đã xác minh cần đối soát</dt>
                <dd className="adm-kpi-value">{overview.transactionsRequiringReconciliation}</dd>
              </div>
            </dl>
          )}
        </div>
      </section>

      <section className="adm-card">
        {detailId ? (
          <>
            <div className="adm-card-head">
              <div className="adm-card-title-group">
                <button
                  className="adm-btn adm-btn-secondary adm-btn-sm"
                  type="button"
                  onClick={() => setDetailId(undefined)}
                >
                  Về danh sách
                </button>
              </div>
            </div>
            <div className="adm-card-body">
              {detailError && <p role="alert" className="adm-alert">{detailError}</p>}
              {!detail && !detailError && <p role="status" className="adm-hint">Đang tải chi tiết…</p>}
              {detail && <BookingDetail detail={detail} />}
            </div>
          </>
        ) : (
          <>
            <div className="adm-card-head">
              <div className="adm-card-title-group">
                <h2>Danh sách đặt chỗ</h2>
                {result && <span className="adm-count-pill">{result.items.length} mục</span>}
              </div>
            </div>

            <div className="adm-card-body">
              <form className="adm-filter-panel" onSubmit={search}>
                <div className="adm-filter-grid">
                  <label className="adm-field">
                    Mã đặt chỗ
                    <input
                      name="reference"
                      maxLength={100}
                      placeholder="VD: BK-..."
                      defaultValue={new URLSearchParams(selection.filters).get('reference') ?? ''}
                    />
                  </label>
                  <label className="adm-field">
                    Tuyến
                    <select name="routeId" defaultValue={new URLSearchParams(selection.filters).get('routeId') ?? ''}>
                      <option value="">Tất cả tuyến</option>
                      {routes.map(route => <option key={route.id} value={route.id}>{route.name}</option>)}
                    </select>
                  </label>
                  <label className="adm-field">
                    Mã chuyến (UUID)
                    <input
                      name="tripId"
                      placeholder="UUID chuyến xe"
                      defaultValue={new URLSearchParams(selection.filters).get('tripId') ?? ''}
                    />
                  </label>
                  <label className="adm-field">
                    Ngày lên xe
                    <input
                      name="travelDate"
                      type="date"
                      defaultValue={new URLSearchParams(selection.filters).get('travelDate') ?? ''}
                    />
                  </label>
                  <StatusFilter
                    name="bookingStatus"
                    label="Trạng thái đặt chỗ"
                    values={bookingStatuses}
                    filters={selection.filters}
                  />
                  <StatusFilter
                    name="paymentStatus"
                    label="Trạng thái lần thanh toán"
                    values={paymentStatuses}
                    filters={selection.filters}
                  />
                </div>
                {routeError && <p role="alert" className="adm-alert">Không thể tải danh sách tuyến. {routeError}</p>}
                <div className="adm-filter-actions">
                  <button className="adm-btn adm-btn-primary" type="submit">Tìm đặt chỗ</button>
                </div>
              </form>

              {listError && <p role="alert" className="adm-alert">{listError}</p>}
              {!result && !listError && <p role="status" className="adm-hint">Đang tải danh sách…</p>}
              {result?.items.length === 0 && <p className="adm-empty">Không có đặt chỗ phù hợp.</p>}

              {result && result.items.length > 0 && (
                <div className="adm-booking-list">
                  {result.items.map(booking => (
                    <article
                      key={booking.bookingId}
                      className={`adm-booking-row is-status-${statusBadgeTone(booking.status).replace('is-', '')}`}
                    >
                      <div className="adm-booking-info">
                        <div className="adm-booking-top">
                          <h3 className="adm-mono">{booking.reference}</h3>
                          <span className={`adm-badge ${statusBadgeTone(booking.status)}`}>
                            {labels[booking.status] ?? booking.status}
                          </span>
                        </div>
                        <p className="adm-booking-route">
                          {booking.routeName ?? booking.tripId} · {journey(booking)}
                        </p>
                        <div className="adm-booking-meta">
                          {booking.contactName && <p>{booking.contactName}</p>}
                          {booking.boardingTime && <p>Lên xe: {dateTime.format(new Date(booking.boardingTime))}</p>}
                        </div>
                      </div>
                      <div className="adm-booking-aside">
                        <span className="adm-amount">{money.format(booking.totalAmountVnd)}</span>
                        <button
                          type="button"
                          className="adm-btn adm-btn-secondary adm-btn-sm"
                          aria-label={'Xem ' + booking.reference}
                          onClick={() => {
                            setDetail(undefined)
                            setDetailError('')
                            setDetailId(booking.bookingId)
                          }}
                        >
                          Xem chi tiết
                        </button>
                      </div>
                    </article>
                  ))}
                </div>
              )}

              {result && (selection.page > 0 || result.hasNext) && (
                <nav className="adm-pagination" aria-label="Phân trang đặt chỗ">
                  <button
                    type="button"
                    className="adm-btn adm-btn-secondary adm-btn-sm"
                    disabled={selection.page === 0}
                    onClick={() => load(selection.filters, selection.page - 1)}
                  >
                    Trang trước
                  </button>
                  <span className="adm-pagination-label">Trang {selection.page + 1}</span>
                  <button
                    type="button"
                    className="adm-btn adm-btn-secondary adm-btn-sm"
                    disabled={!result.hasNext}
                    onClick={() => load(selection.filters, selection.page + 1)}
                  >
                    Trang sau
                  </button>
                </nav>
              )}
            </div>
          </>
        )}
      </section>
    </section>
  )
}

function StatusFilter({ name, label, values, filters }: { name: string; label: string; values: string[]; filters: string }) {
  return (
    <label className="adm-field">
      {label}
      <select name={name} defaultValue={new URLSearchParams(filters).get(name) ?? ''}>
        <option value="">Tất cả</option>
        {values.map(value => <option key={value} value={value}>{labels[value]}</option>)}
      </select>
    </label>
  )
}

function BookingDetail({ detail }: { detail: Detail }) {
  const { booking, seats, payments, reconciliation, refunds } = detail
  return (
    <section className="adm-detail-wrap">
      <div className="adm-detail-hero">
        <div className="adm-detail-hero-main">
          <div className="adm-booking-top">
            <h2>{booking.reference}</h2>
            <span className={`adm-badge ${statusBadgeTone(booking.status)}`}>
              {labels[booking.status] ?? booking.status}
            </span>
          </div>
          <p>{booking.routeName ?? booking.tripId} · {journey(booking)} · {money.format(booking.totalAmountVnd)}</p>
        </div>
        {(booking.boardingTime || booking.alightingTime) && (
          <div className="adm-time-chips">
            {booking.boardingTime && <p className="adm-time-chip">Lên xe {dateTime.format(new Date(booking.boardingTime))}</p>}
            {booking.alightingTime && <p className="adm-time-chip">Xuống xe {dateTime.format(new Date(booking.alightingTime))}</p>}
          </div>
        )}
      </div>

      <div className="adm-detail-grid">
        <div className="adm-subcard">
          <h3>Thông tin liên hệ</h3>
          <p>{[booking.contactName, booking.contactEmail, booking.contactPhone].filter(Boolean).join(' · ') || 'Chưa có bản lưu thông tin liên hệ.'}</p>
        </div>

        <div className="adm-subcard">
          <h3>Ghế và vé</h3>
          {seats.length ? (
            <ul className="adm-record-list">
              {seats.map(seat => (
                <li key={seat.physicalSeatId} className="adm-record-item">
                  {seat.seatLabel ?? seat.physicalSeatId} · {seat.travellerName} · {money.format(seat.fareAmountVnd)} ·{' '}
                  {seat.ticketCode && seat.ticketStatus
                    ? seat.ticketCode + ' · ' + (labels[seat.ticketStatus] ?? seat.ticketStatus)
                    : 'Chưa phát vé'}
                </li>
              ))}
            </ul>
          ) : (
            <p className="adm-hint">Chưa có ghế.</p>
          )}
        </div>

        <div className="adm-subcard is-emerald">
          <h3>Thanh toán</h3>
          {payments.length ? (
            <ul className="adm-record-list">
              {payments.map(payment => (
                <li key={payment.transactionId ?? payment.reference} className="adm-record-item">
                  <strong>
                    {payment.reference} · {labels[payment.status] ?? payment.status} · Yêu cầu {money.format(payment.attemptAmountVnd)}
                    {payment.verifiedAmountVnd !== null && ' · Đã xác minh ' + money.format(payment.verifiedAmountVnd)}
                  </strong>
                  <div>Thời điểm thanh toán: {payment.paidAt ? dateTime.format(new Date(payment.paidAt)) : 'Chưa có dữ liệu'}</div>
                  <div>Thời điểm hệ thống xác minh: {payment.verifiedAt ? dateTime.format(new Date(payment.verifiedAt)) : 'Chưa có dữ liệu'}</div>
                </li>
              ))}
            </ul>
          ) : (
            <p className="adm-hint">Chưa có lần thanh toán.</p>
          )}
        </div>

        <div className="adm-subcard is-amber">
          <h3>Đối soát</h3>
          {reconciliation.length ? (
            <ul className="adm-record-list">
              {reconciliation.map(item => (
                <li key={[item.reference, item.transactionId, item.reason].join(':')} className="adm-record-item">
                  {item.reference} · {labels[item.status] ?? item.status} · {item.reason}
                  {item.affectedAmountVnd !== null && ' · ' + money.format(item.affectedAmountVnd)}
                </li>
              ))}
            </ul>
          ) : (
            <p className="adm-hint">Không có hồ sơ đối soát.</p>
          )}
        </div>

        <div className="adm-subcard is-amber">
          <h3>Hoàn tiền</h3>
          {refunds.length ? (
            <ul className="adm-record-list">
              {refunds.map((refund, index) => (
                <li key={refund.transactionId + ':' + index} className="adm-record-item">
                  <div>Số tiền yêu cầu hoàn: {money.format(refund.requestedAmountVnd)}</div>
                  <div>Số tiền đã hoàn: {money.format(refund.completedAmountVnd)}</div>
                  <div>Trạng thái: {labels[refund.status] ?? refund.status}</div>
                  <div>Mã giao dịch gốc: {refund.transactionId}</div>
                  <div>{refund.reason}</div>
                </li>
              ))}
            </ul>
          ) : (
            <p className="adm-hint">Không có yêu cầu hoàn tiền.</p>
          )}
        </div>
      </div>
    </section>
  )
}
