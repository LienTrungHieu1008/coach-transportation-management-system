import { BookingJourney, HoldTimer } from './BookingJourney'
import { JourneyIcon } from '../journey/JourneyIcon'
import logo from './vnpay.svg'
import { useEffect, useRef, useState } from 'react'
import { useNavigation } from '../../shared/navigation/navigationContext'
import { useSession } from '../../shared/session/sessionContext'
import { useCountdown } from './useCountdown'
import { PaymentNotes } from './BookingDetail'
import { detail, label, message, money, payment, reconcile, recoverPayment, startPayment, type Detail, type Payment } from './bookingApi'

export function PaymentPage() {
  const { user } = useSession()
  const { navigate } = useNavigation()
  const id = user && recoverPayment(user.accountId)
  return <section className="page-section wrap booking-page">
    <button className="back-link" onClick={() => navigate('my-bookings')}><JourneyIcon name="arrowLeft" /> Về đặt chỗ của tôi</button>
    {id ? <PaymentView key={id} id={id} /> : <p className="panel">Chọn một đặt chỗ để thanh toán.</p>}
  </section>
}

function PaymentView({ id }: { id: string }) {
  const { navigate } = useNavigation()
  const [booking, setBooking] = useState<Detail>()
  const [result, setResult] = useState<Payment>()
  const [revision, setRevision] = useState(0)
  const [notice, setNotice] = useState('')
  const [busy, setBusy] = useState(false)
  const action = useRef<AbortController | null>(null)
  const [key, setKey] = useState<string | null>(null)
  const left = useCountdown(result)
  useEffect(() => () => action.current?.abort(), [])
  useEffect(() => {
    const request = new AbortController()
    const stop = Date.now() + 60_000
    let timer: number | undefined
    async function refresh() {
      try {
        const value = await payment(id, request.signal)
        if (request.signal.aborted) return
        setResult(value)
        if (Date.now() < stop && (value.paymentStatus === 'Pending' || value.paymentStatus === 'Unknown')) {
          timer = window.setTimeout(() => void refresh(), 3000)
        }
      } catch (error) {
        if (!request.signal.aborted) setNotice(message(error))
      }
    }
    void detail(id, request.signal).then(value => {
      if (!request.signal.aborted) setBooking(value)
    }).catch(error => { if (!request.signal.aborted) setNotice(message(error)) })
    void refresh()
    return () => { request.abort(); window.clearTimeout(timer) }
  }, [id, revision])

  async function act(query: boolean) {
    if (action.current) return
    const request = new AbortController()
    action.current = request
    setBusy(true)
    setNotice('')
    try {
      if (query) {
        await reconcile(id, request.signal)
        setNotice('Đã gửi yêu cầu kiểm tra giao dịch.')
      } else {
        const requestKey = key ?? crypto.randomUUID()
        setKey(requestKey)
        const attempt = await startPayment(id, requestKey, request.signal)
        if (request.signal.aborted) return
        setKey(null)
        if (attempt.checkoutUrl) {
          const url = new URL(attempt.checkoutUrl)
          if (url.protocol !== 'https:' && !(url.protocol === 'http:' && ['localhost', '127.0.0.1'].includes(url.hostname))) {
            throw new Error('Invalid checkout URL')
          }
          window.location.assign(url)
          return
        }
      }
    } catch (error) {
      if (!request.signal.aborted) setNotice(message(error))
    } finally {
      if (!request.signal.aborted) {
        action.current = null
        setBusy(false)
        setRevision(value => value + 1)
      }
    }
  }

  const pending = result?.paymentStatus === 'Pending' || result?.paymentStatus === 'Unknown'
  const payable = result?.bookingStatus === 'Pending' && left > 0 && result.paymentStatus !== 'Succeeded'
    && (!pending || (result.paymentStatus === 'Pending' && key !== null))
    && (result.attempts.length < 3 || key !== null)
  const valid = result?.tickets.filter(ticket => ticket.status === 'Valid') ?? []
  return <>
    <header className="bk-heading"><h1>Thanh toán</h1><span className="bk-sandbox">VNPay Sandbox</span>
      {booking && <p><code className="inline-code">{booking.booking.bookingReference}</code></p>}</header>
    {notice && <p className="panel" role="status">{notice}</p>}
    {booking && result ? <div className="bk-checkout">
      <div className="bk-stack">
        <article className="bk-box">
          <h2>{booking.booking.journey.routeName}</h2>
          <BookingJourney booking={booking.booking} />
          {booking.seats.map(seat => <div className="bk-traveller" key={seat.physicalSeatId}>
            <b>{seat.label}</b><span>{seat.travellerName}</span><strong>{money(seat.fareAmountVnd)}</strong>
          </div>)}
        </article>
        <article className="bk-box">
          <h2>Phương thức thanh toán</h2>
          <div className="bk-provider"><img src={logo} alt="VNPay" /> Cổng thanh toán VNPay <JourneyIcon name="check" /></div>
        </article>
        <article className="bk-box bk-log" data-state={result.paymentStatus}>
          <h2>Lịch sử thanh toán</h2>
          <p role="status">{pending ? 'Đang xác minh giao dịch từ máy chủ…' : label(result.paymentStatus)}</p>
          {result.attempts.map(attempt => <p key={attempt.attemptId}>Lượt {attempt.attemptOrdinal} · {label(attempt.status)} · {money(attempt.amountVnd)}</p>)}
          <PaymentNotes refunds={result.refunds} reconciliation={result.reconciliation} />
          {result.bookingStatus === 'Confirmed' && valid.length > 0 && <>
            <h3>Vé đã phát hành</h3>
            {valid.map(ticket => <p key={ticket.ticketCode}><code className="inline-code">{ticket.ticketCode}</code></p>)}
            <button className="outline-button" onClick={() => navigate('my-bookings')}>Xem vé của tôi</button>
          </>}
        </article>
      </div>
      <aside className="bk-pay">
        <h2>Tổng thanh toán</h2><p className="booking-amount tabular-value">{money(booking.booking.totalAmountVnd)}</p>
        {result.bookingStatus === 'Pending' && <HoldTimer left={left} />}
        {result.bookingStatus !== 'Pending' && <p>{label(result.bookingStatus)}</p>}
        {result.bookingStatus === 'Pending' && left > 0 && <p>Còn {Math.max(0, 3 - result.attempts.length)} lượt thanh toán</p>}
        <div className="booking-actions">
          {payable && <button className="primary-button" disabled={busy} onClick={() => void act(false)}>
            {key ? 'Tiếp tục lượt thanh toán' : result.attempts.length ? 'Thử thanh toán lại' : 'Thanh toán qua VNPay'}
          </button>}
          {pending && <button className="outline-button" disabled={busy} onClick={() => void act(true)}>Yêu cầu đối soát</button>}
          <button className="outline-button" disabled={busy} onClick={() => { setNotice(''); setRevision(value => value + 1) }}>Kiểm tra trạng thái</button>
        </div>
      </aside>
    </div> : notice ? <button className="outline-button" onClick={() => { setNotice(''); setRevision(value => value + 1) }}>Tải lại</button>
      : <p role="status">Đang xác minh giao dịch từ máy chủ…</p>}
  </>
}
