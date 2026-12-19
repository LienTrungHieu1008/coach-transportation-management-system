import { Badge, BookingJourney } from './BookingJourney'
import { JourneyIcon } from '../journey/JourneyIcon'
import { useEffect, useRef, useState } from 'react'
import { ApiClientError } from '../../shared/api/httpClient'
import { cancel, label, message, money, quoteCancellation, time, type Detail, type Quote } from './bookingApi'

export function BookingDetail({ data, reload }: { data: Detail; reload: () => void }) {
  const { booking, seats } = data
  const dialog = useRef<HTMLDialogElement>(null)
  const trigger = useRef<HTMLButtonElement>(null)
  const [open, setOpen] = useState(false)
  const [quote, setQuote] = useState<Quote>()
  const [busy, setBusy] = useState(false)
  const [notice, setNotice] = useState('')
  const [copied, setCopied] = useState('')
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

  return <>
    <div className="bk-summary">
      <h2>{booking.journey.routeName}</h2>
      <span>{booking.seatCount} ghế</span>
      <strong>{money(booking.totalAmountVnd)}</strong>
      <p>{label(booking.paymentStatus)}</p>
      <PaymentNotes refunds={data.refunds} reconciliation={data.reconciliation} />
    </div>
    <h2>Vé điện tử</h2>
    <div className="booking-cards">
      {seats.map(seat => <article className="bk-ticket" key={seat.physicalSeatId}>
        <div className="bk-ticket-top">
          <header><b>BusTrip</b><span>Vé điện tử</span></header>
          <BookingJourney booking={booking} />
        </div>
        <div className="bk-ticket-bottom">
          <header><div><small>Hành khách</small><h3>{seat.travellerName}</h3></div>
            <strong className="bk-seat">Ghế {seat.label}</strong></header>
          <p>{money(seat.fareAmountVnd)}</p>
        {seat.ticket ? <>
          <p><Badge status={seat.ticket.status} /></p>
          <p><code className="inline-code">{seat.ticket.ticketCode}</code></p>
          <p>Phát hành lúc {time(seat.ticket.issuedAt)}</p>
          {seat.ticket.checkedInAt && <p>Check-in lúc {time(seat.ticket.checkedInAt)}</p>}
          <button className="outline-button" type="button" onClick={() => {
            void navigator.clipboard.writeText(seat.ticket!.ticketCode)
              .then(() => setCopied('Đã sao chép mã vé.'), () => setCopied('Không thể sao chép. Bạn có thể chọn mã vé thủ công.'))
          }}>Sao chép mã vé ghế {seat.label}</button>
        </> : <p>Chưa phát hành vé</p>}
        </div>
      </article>)}
    </div>
    <p role="status">{copied}</p>
    {notice && !open && <p role="status">{notice}</p>}
    {(booking.bookingStatus === 'Pending' || booking.bookingStatus === 'Confirmed') &&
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
      <strong>{booking.journey.routeName}</strong>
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
        {quote.reasonCodes.map(code => <p key={code}>{reasons[code] ?? 'Đặt chỗ chưa đủ điều kiện hủy.'}</p>)}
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

export function PaymentNotes({ refunds, reconciliation }: Pick<Detail, 'refunds' | 'reconciliation'>) {
  return <>
    {refunds.map(refund => <p key={refund.refundId}>Khoản hoàn {money(refund.requestedAmountVnd)} · {
      refund.status === 'Pending' ? 'Chờ hoàn ngoài ứng dụng' : label(refund.status)
    }</p>)}
    {reconciliation.map((review, index) => <p key={index}>Đối soát · {review.status === 'Open' ? 'Đang xử lý' : label(review.status)}
      {review.affectedAmountVnd !== null && ' · ' + money(review.affectedAmountVnd)}</p>)}
  </>
}
