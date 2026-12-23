import { Badge, BookingJourney, HoldTimer, TicketJourney } from './BookingJourney'
import { JourneyIcon } from '../journey/JourneyIcon'
import { useEffect, useRef, useState } from 'react'
import { ApiClientError } from '../../shared/api/httpClient'
import { useNavigation } from '../../shared/navigation/navigationContext'
import { useSession } from '../../shared/session/sessionContext'
import { useCountdown } from './useCountdown'
import {
  routeTitle, cancel, checkoutState, label, message, money, payment, quoteCancellation, reconcile,
  selectPayment, time, type Detail, type Payment, type Quote,
} from './bookingApi'

export function BookingDetail({ data, reload, returned }: { returned?: boolean; data: Detail; reload: () => void }) {
  const { booking, seats } = data
  const dialog = useRef<HTMLDialogElement>(null)
  const trigger = useRef<HTMLButtonElement>(null)
  const [open, setOpen] = useState(false)
  const [quote, setQuote] = useState<Quote>()
  const [busy, setBusy] = useState(false)
  const [notice, setNotice] = useState('')
  const [copied, setCopied] = useState({ code: '', message: '' })
  const receipt = useRef<HTMLDialogElement>(null)
  const tickets = useRef<HTMLHeadingElement>(null)
  const awaitingPayment = useRef(returned || booking.bookingStatus === 'Pending')
  const hasTickets = seats.some(seat => seat.ticket)

  useEffect(() => {
    if (awaitingPayment.current && booking.bookingStatus === 'Confirmed' && booking.paymentStatus === 'Succeeded') {
      awaitingPayment.current = false
      receipt.current?.showModal()
    }
  }, [booking.bookingStatus, booking.paymentStatus])

  function viewTickets() {
    receipt.current?.close()
    tickets.current?.focus({ preventScroll: true })
    tickets.current?.scrollIntoView({ block: 'start' })
  }
  const active = useRef(false)

  async function preview() {
    setQuote(undefined)
    setBusy(true)
    try { setQuote(await quoteCancellation(booking.bookingId)) }
    catch (error) { setNotice(message(error)) }
    finally { setBusy(false) }
  }

  async function confirm() {
    if (!quote?.eligible || active.current) return
    active.current = true
    setBusy(true)
    try {
      await cancel(booking.bookingId, quote)
      dialog.current?.close()
      setNotice('Đã hủy đặt chỗ.')
      reload()
    } catch (error) {
      setQuote(undefined)
      if (error instanceof ApiClientError && error.body?.code === 'CANCELLATION_PREVIEW_CHANGED') {
        setNotice('Điều kiện hủy đã thay đổi. Hãy xem lại báo giá trước khi xác nhận.')
      } else {
        dialog.current?.close()
        setNotice('Đang tải lại đặt chỗ để kiểm tra kết quả hủy.')
        reload()
      }
    } finally {
      active.current = false
      setBusy(false)
    }
  }

  useEffect(() => {
    if (booking.bookingStatus === 'Cancelled') dialog.current?.close()
  }, [booking.bookingStatus])

  const { navigate } = useNavigation()
  const { user } = useSession()
  const [status, setStatus] = useState<Payment>()
  const [checking, setChecking] = useState(false)
  const [paymentError, setPaymentError] = useState('')
  const left = useCountdown({ expiresAt: booking.expiresAt, serverTime: data.serverTime })
  const expired = booking.bookingStatus === 'Expired' || (booking.bookingStatus === 'Pending' && !left)
  const { waiting, payable } = checkoutState(booking.bookingStatus === 'Pending' ? status : undefined, user?.accountId ?? '', booking.bookingId, left)

  useEffect(() => {
    if (booking.bookingStatus !== 'Pending') return
    const request = new AbortController()
    let timer: number | undefined
    const end = Date.now() + 60000
    async function check() {
      try {
        const value = await payment(booking.bookingId, request.signal)
        if (request.signal.aborted) return
        setStatus(value)
        setPaymentError('')
        if (value.bookingStatus !== booking.bookingStatus || value.paymentStatus !== booking.paymentStatus) {
          reload()
        } else if (Date.now() < end && ['Pending', 'Unknown'].includes(value.paymentStatus ?? '')) {
          timer = window.setTimeout(check, 3000)
        }
      } catch (error) {
        if (!request.signal.aborted) setPaymentError(message(error))
      }
    }
    void check()
    return () => { request.abort(); window.clearTimeout(timer) }
  }, [booking, reload])

  async function copy(code: string) {
    try {
      await navigator.clipboard.writeText(code)
      setCopied({ code, message: 'Đã sao chép' })
    } catch {
      setCopied({ code, message: 'Không thể sao chép. Hãy chọn mã thủ công.' })
    }
  }

  async function refresh() {
    setBusy(true)
    try {
      if (waiting) {
        await reconcile(booking.bookingId, new AbortController().signal)
        setChecking(true)
      }
      reload()
    } catch (error) { setPaymentError(message(error)) }
    finally { setBusy(false) }
  }

  return <>
    <dialog ref={receipt} className="bk-receipt" aria-labelledby="payment-success">
      <button className="bk-close" aria-label="Đóng" onClick={() => receipt.current?.close()}>×</button>
      <div className="bk-celebrate" aria-hidden="true">
        ✓
        {Array.from({ length: 24 }, (_, i) =>
          <i key={i} style={{ transform: `rotate(${i * 15}deg)` }} />)}
      </div>
      <h2 id="payment-success">Thanh toán thành công</h2>
      <strong>{money(booking.totalAmountVnd)}</strong>
      {hasTickets && <button className="primary-button" onClick={viewTickets}>Xem vé điện tử</button>}
    </dialog>
    <header className="bk-box bk-overview">
      <Badge status={expired ? 'Expired' : booking.bookingStatus} />
      <h1>{routeTitle(booking.journey.routeName)}</h1>
      <BookingJourney booking={booking} />
      <div className="booking-actions">
        <span>Mã đặt chỗ <code className="inline-code">{booking.bookingReference}</code></span>
        <button className="outline-button" onClick={() => void copy(booking.bookingReference)}>Sao chép</button>
        <span role="status">{copied.code === booking.bookingReference && copied.message}</span>
        {hasTickets && <button className="primary-button" onClick={viewTickets}>Xem vé điện tử</button>}
      </div>
    </header>
    <div className="booking-cards">
      <section className="bk-box">
        <h2>Hành khách và ghế</h2>
        <p>Số điện thoại liên hệ · {data.contactPhone || 'Chưa có thông tin'}</p>
        {seats.map(seat => <div className="bk-traveller" key={seat.physicalSeatId}>
          <b>{seat.label}</b><span>{seat.travellerName}</span><strong>{money(seat.fareAmountVnd)}</strong>
        </div>)}
      </section>
      <section className="bk-box">
        <h2>Thanh toán · {money(booking.totalAmountVnd)}</h2>
        <p role={booking.paymentStatus === 'Failed' ? 'alert' : 'status'}>{waiting ? 'Đang chờ xác nhận thanh toán' : label(booking.paymentStatus)}</p>
        {checking && waiting && !paymentError && <p role="status">Đã gửi yêu cầu kiểm tra. Vui lòng đợi kết quả trước khi thanh toán lại.</p>}
        <PaymentNotes refunds={data.refunds} reconciliation={data.reconciliation} />
        {booking.bookingStatus === 'Pending' && !expired && <HoldTimer left={left} />}
        {expired && <p role="alert">Đã hết hạn giữ ghế. Vui lòng chọn lại chuyến.</p>}
        {paymentError && <p role="alert">{paymentError}</p>}
        <div className="booking-actions">
          {expired && <button className="primary-button" onClick={() => navigate('home')}>Chọn chuyến khác</button>}
          {payable && user && !paymentError && <button className="primary-button" onClick={() => {
            selectPayment(user.accountId, booking.bookingId)
            navigate('payment')
          }}>{status?.paymentStatus === 'Failed' ? 'Thanh toán lại' : 'Tiếp tục thanh toán'}</button>}
          {(waiting || paymentError) && <button disabled={busy} className="outline-button" onClick={() => void refresh()}>Kiểm tra lại thanh toán</button>}
          {booking.bookingStatus === 'Pending' && !expired && !waiting && status && status.attempts.length >= 3 && <p role="alert">Đã hết lượt thanh toán.</p>}
        </div>
      </section>
    </div>
    <h2 ref={tickets} tabIndex={-1} className="bk-ticket-title">Vé điện tử</h2>
    {!hasTickets && <p>Chưa phát hành vé.</p>}
    {seats.map(seat => {
      const ticket = seat.ticket
      if (!ticket) return null
      return <article className="bk-ticket" key={seat.physicalSeatId} aria-label={`Vé ghế ${seat.label}`}>
        <header>
          <b><JourneyIcon name="bus" /> BusTrip</b>
          <span>Vé xe khách</span>
          <b aria-hidden="true">BusTrip</b>
        </header>
        <div className="bk-pass-body">
          <div className="bk-pass-name"><small>Hành khách</small><b>{seat.travellerName}</b></div>
          <TicketJourney booking={booking} />
          <div className="bk-pass-code"><small>Mã vé</small><code>{ticket.ticketCode}</code></div>
        </div>
        <div className="bk-stamp">
          {ticket.status !== 'Valid' && <Badge status={ticket.status} />}
          <div><small>Số ghế</small><strong>{seat.label}</strong></div>
          <div><small>Giá vé</small><b>{money(seat.fareAmountVnd)}</b></div>
          <button className="primary-button" aria-label={`Sao chép mã vé ghế ${seat.label}`}
            onClick={() => void copy(ticket.ticketCode)}>Sao chép mã vé</button>
          {copied.code === ticket.ticketCode && <span role="status">{copied.message}</span>}
        </div>
        <div className="bk-pass-bar">
          <span>Phát hành {time(ticket.issuedAt)}</span>
          {ticket.checkedInAt && <span>Check-in {time(ticket.checkedInAt)}</span>}
        </div>
      </article>
    })}

    {notice && !open && <p role="status">{notice}</p>}
    {!expired && (booking.bookingStatus === 'Pending' || booking.bookingStatus === 'Confirmed') &&
      <button ref={trigger} type="button" className="outline-button" onClick={() => {
        setNotice('')
        dialog.current?.showModal()
        setOpen(true)
        void preview()
      }}>Xem điều kiện hủy</button>}
    <dialog ref={dialog} className="modal-card booking-dialog" aria-labelledby="cancel-title"
      onCancel={event => { if (active.current) event.preventDefault() }}
      onClose={() => { setOpen(false); trigger.current?.focus() }}>
      <h2 id="cancel-title"><JourneyIcon name="alert" /> Hủy đặt chỗ</h2>
      <strong>{routeTitle(booking.journey.routeName)}</strong>
      <p>{time(booking.boardingTime)}</p>
      <p>Toàn bộ ghế {seats.map(seat => seat.label).join(', ')} sẽ được hủy.</p>
      {notice && open && <p role="alert">{notice}</p>}
      {quote && <>
        <dl className="booking-totals">
          <dt>Đã thanh toán</dt><dd>{money(quote.paidFareAmountVnd)}</dd>
          <dt>Phí hủy</dt><dd>{money(quote.cancellationChargeVnd)}</dd>
          <dt>Khoản cần hoàn</dt><dd>{money(quote.refundAmountVnd)}</dd>
        </dl>
        <p>Đặt chỗ đã xác nhận đủ điều kiện được hoàn 90%. Khoản hoàn được xử lý ngoài ứng dụng.</p>
        {quote.reasonCodes.map(code => <p role="alert" key={code}>{reasons[code] ?? 'Đặt chỗ chưa đủ điều kiện hủy.'}</p>)}
      </>}
      <div className="booking-actions">
        <button autoFocus type="button" className="outline-button" disabled={busy} onClick={() => dialog.current?.close()}>Giữ đặt chỗ</button>
        {!quote && <button type="button" className="primary-button" disabled={busy} onClick={() => void preview()}>
          {busy ? 'Đang kiểm tra…' : 'Xem lại điều kiện'}
        </button>}
        {quote?.eligible && <button type="button" className="primary-button bk-danger" disabled={busy} onClick={() => void confirm()}>Xác nhận hủy</button>}
      </div>
    </dialog>
  </>
}

const reasons: Record<string, string> = {
  ALREADY_CANCELLED: 'Đặt chỗ đã hủy.',
  BOOKING_EXPIRED: 'Đặt chỗ đã hết hạn.',
  CANCELLATION_CUTOFF_PASSED: 'Còn dưới 12 giờ trước giờ lên tại điểm đón.',
  TICKET_ALREADY_CHECKED_IN: 'Đặt chỗ có vé đã check-in.',
}

const refundProgress = {
  Manual: 'Chờ hoàn ngoài ứng dụng',
  Queued: 'Đang xử lý hoàn tiền',
  Processing: 'Đang xử lý hoàn tiền',
  Review: 'Cần đối soát hoàn tiền',
}

export function PaymentNotes({ refunds, reconciliation }: Pick<Detail, 'refunds' | 'reconciliation'>) {
  return <>
    {refunds.map(refund => <p key={refund.refundId}>Khoản hoàn {money(refund.requestedAmountVnd)} · {
      refund.status === 'Pending' ? refundProgress[refund.processing ?? 'Manual'] : label(refund.status)
    }{refund.verifiedAt && ' · ' + time(refund.verifiedAt)
    }{refund.status === 'Failed' && ' · Vui lòng liên hệ hỗ trợ.'
    }</p>)}
    {reconciliation.map((review, index) => <p key={index}>Đối soát · {review.status === 'Open' ? 'Đang xử lý' : label(review.status)}
      {review.affectedAmountVnd !== null && ' · ' + money(review.affectedAmountVnd)}</p>)}
  </>
}
