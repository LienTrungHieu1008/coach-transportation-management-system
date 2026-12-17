import { useEffect, useState, type FormEvent } from 'react'
import { apiRequest } from '../../shared/api/httpClient'
import { adminApi, type Route } from './adminApi'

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
type Booking = {
  bookingId: string; reference: string; status: string; tripId: string
  routeName?: string; fromStopId: string; toStopId: string; fromStopName?: string; toStopName?: string
  contactName: string | null; contactEmail: string | null; contactPhone: string | null
  boardingTime: string | null; alightingTime: string | null; totalAmountVnd: number
}
type Overview = {
  bookingCount: number; ticketCounts: { valid: number; checkedIn: number; cancelled: number }
  verifiedPaymentAmountVnd: number; transactionsRequiringReconciliation: number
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
    <section className="page-section">
      <div className="panel handoff-card">
        <h1>Quản lý đặt chỗ</h1>
        <h2>Tổng quan</h2>
        {overviewError && <p role="alert">{overviewError}</p>}
        {!overview && !overviewError && <p role="status">Đang tải tổng quan…</p>}
        {overview && <dl className="handoff-form">
          <div><dt>Đặt chỗ</dt><dd>{overview.bookingCount}</dd></div>
          <div><dt>Vé hợp lệ</dt><dd>{overview.ticketCounts.valid}</dd></div>
          <div><dt>Vé đã check-in</dt><dd>{overview.ticketCounts.checkedIn}</dd></div>
          <div><dt>Vé đã hủy</dt><dd>{overview.ticketCounts.cancelled}</dd></div>
          <div><dt>Tiền thanh toán đã xác minh</dt><dd>{money.format(overview.verifiedPaymentAmountVnd)}</dd></div>
          <div><dt>Giao dịch đã xác minh cần đối soát</dt><dd>{overview.transactionsRequiringReconciliation}</dd></div>
        </dl>}
      </div>
      <div className="panel handoff-card">
        {detailId ? <>
          <button className="outline-button" type="button" onClick={() => setDetailId(undefined)}>Về danh sách</button>
          {detailError && <p role="alert">{detailError}</p>}
          {!detail && !detailError && <p role="status">Đang tải chi tiết…</p>}
          {detail && <BookingDetail detail={detail} />}
        </> : <section>
          <h2>Danh sách đặt chỗ</h2>
          <form className="handoff-form" onSubmit={search}>
            <label className="field">Mã đặt chỗ<input name="reference" maxLength={100} defaultValue={new URLSearchParams(selection.filters).get('reference') ?? ''} /></label>
            <label className="field">Tuyến<select name="routeId" defaultValue={new URLSearchParams(selection.filters).get('routeId') ?? ''}>
              <option value="">Tất cả tuyến</option>
              {routes.map(route => <option key={route.id} value={route.id}>{route.name}</option>)}
            </select></label>
            {routeError && <p role="alert">Không thể tải danh sách tuyến. {routeError}</p>}
            <label className="field">Mã chuyến (UUID)<input name="tripId" defaultValue={new URLSearchParams(selection.filters).get('tripId') ?? ''} /></label>
            <label className="field">Ngày lên xe<input name="travelDate" type="date" defaultValue={new URLSearchParams(selection.filters).get('travelDate') ?? ''} /></label>
            <StatusFilter name="bookingStatus" label="Trạng thái đặt chỗ" values={bookingStatuses} filters={selection.filters} />
            <StatusFilter name="paymentStatus" label="Trạng thái lần thanh toán" values={paymentStatuses} filters={selection.filters} />
            <button className="primary-button" type="submit">Tìm đặt chỗ</button>
          </form>
          {listError && <p role="alert">{listError}</p>}
          {!result && !listError && <p role="status">Đang tải danh sách…</p>}
          {result?.items.length === 0 && <p>Không có đặt chỗ phù hợp.</p>}
          {result && result.items.map(booking => (
            <article key={booking.bookingId} className="panel handoff-card">
              <h3>{booking.reference} · {labels[booking.status] ?? booking.status}</h3>
              <p>{booking.routeName ?? booking.tripId} · {journey(booking)}</p>
              {booking.contactName && <p>{booking.contactName}</p>}
              <button type="button" className="outline-button" aria-label={'Xem ' + booking.reference} onClick={() => {
                setDetail(undefined)
                setDetailError('')
                setDetailId(booking.bookingId)
              }}>Xem chi tiết</button>
            </article>
          ))}
          {result && (selection.page > 0 || result.hasNext) && <nav aria-label="Phân trang đặt chỗ">
            <button type="button" className="outline-button" disabled={selection.page === 0}
              onClick={() => load(selection.filters, selection.page - 1)}>Trang trước</button>
            <span> Trang {selection.page + 1} </span>
            <button type="button" className="outline-button" disabled={!result.hasNext}
              onClick={() => load(selection.filters, selection.page + 1)}>Trang sau</button>
          </nav>}
        </section>}
      </div>
    </section>
  )
}

function StatusFilter({ name, label, values, filters }: { name: string; label: string; values: string[]; filters: string }) {
  return <label className="field">{label}<select name={name} defaultValue={new URLSearchParams(filters).get(name) ?? ''}>
    <option value="">Tất cả</option>
    {values.map(value => <option key={value} value={value}>{labels[value]}</option>)}
  </select></label>
}

function BookingDetail({ detail }: { detail: Detail }) {
  const { booking, seats, payments, reconciliation, refunds } = detail
  return <section>
    <h2>{booking.reference} · {labels[booking.status] ?? booking.status}</h2>
    <p>{booking.routeName ?? booking.tripId} · {journey(booking)} · {money.format(booking.totalAmountVnd)}</p>
    {booking.boardingTime && <p>Lên xe {dateTime.format(new Date(booking.boardingTime))}</p>}
    {booking.alightingTime && <p>Xuống xe {dateTime.format(new Date(booking.alightingTime))}</p>}
    <h3>Thông tin liên hệ</h3>
    <p>{[booking.contactName, booking.contactEmail, booking.contactPhone].filter(Boolean).join(' · ') || 'Chưa có bản lưu thông tin liên hệ.'}</p>
    <h3>Ghế và vé</h3>
    {seats.length ? <ul>{seats.map(seat => <li key={seat.physicalSeatId}>
      {seat.seatLabel ?? seat.physicalSeatId} · {seat.travellerName} · {money.format(seat.fareAmountVnd)} · {seat.ticketCode && seat.ticketStatus
        ? seat.ticketCode + ' · ' + (labels[seat.ticketStatus] ?? seat.ticketStatus) : 'Chưa phát vé'}
    </li>)}</ul> : <p>Chưa có ghế.</p>}
    <h3>Thanh toán</h3>
    {payments.length ? <ul>{payments.map(payment => <li key={payment.transactionId ?? payment.reference}>
      {payment.reference} · {labels[payment.status] ?? payment.status} · Yêu cầu {money.format(payment.attemptAmountVnd)}
      {payment.verifiedAmountVnd !== null && ' · Đã xác minh ' + money.format(payment.verifiedAmountVnd)}
      <div>Thời điểm thanh toán: {payment.paidAt ? dateTime.format(new Date(payment.paidAt)) : 'Chưa có dữ liệu'}</div>
      <div>Thời điểm hệ thống xác minh: {payment.verifiedAt ? dateTime.format(new Date(payment.verifiedAt)) : 'Chưa có dữ liệu'}</div>
    </li>)}</ul> : <p>Chưa có lần thanh toán.</p>}
    <h3>Đối soát</h3>
    {reconciliation.length ? <ul>{reconciliation.map(item => <li key={[item.reference, item.transactionId, item.reason].join(':')}>
      {item.reference} · {labels[item.status] ?? item.status} · {item.reason}
      {item.affectedAmountVnd !== null && ' · ' + money.format(item.affectedAmountVnd)}
    </li>)}</ul> : <p>Không có hồ sơ đối soát.</p>}
    <h3>Hoàn tiền</h3>
    {refunds.length ? <ul>{refunds.map((refund, index) => <li key={refund.transactionId + ':' + index}>
      <div>Số tiền yêu cầu hoàn: {money.format(refund.requestedAmountVnd)}</div>
      <div>Số tiền đã hoàn: {money.format(refund.completedAmountVnd)}</div>
      <div>Trạng thái: {labels[refund.status] ?? refund.status}</div>
      <div>Mã giao dịch gốc: {refund.transactionId}</div>
      <div>{refund.reason}</div>
    </li>)}</ul> : <p>Không có yêu cầu hoàn tiền.</p>}
  </section>
}
