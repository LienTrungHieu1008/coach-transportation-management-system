import { BookingJourney, HoldTimer } from './BookingJourney'
import { JourneyIcon } from '../journey/JourneyIcon'
import logo from './vnpay.svg'
import { useEffect, useRef, useState } from 'react'
import { useNavigation } from '../../shared/navigation/navigationContext'
import { useSession } from '../../shared/session/sessionContext'
import { useCountdown } from './useCountdown'
import { PaymentNotes } from './BookingDetail'
import { routeTitle, attemptKey, checkoutState, returnKey, detail, label, message, money, payment, reconcile, recoverPayment, startPayment, type Detail, type Payment } from './bookingApi'

export function PaymentPage() {
  const { user } = useSession()
  const { navigate } = useNavigation()
  const id = user && recoverPayment(user.accountId)
  return <section className="page-section wrap booking-page">
    <button className="back-link" onClick={() => navigate('my-bookings')}><JourneyIcon name="arrowLeft" /> Đặt chỗ của tôi</button>
    {id ? <PaymentView key={id} id={id} account={user.accountId} /> : <p className="panel">Chọn một đặt chỗ để thanh toán.</p>}
  </section>
}

function PaymentView({ id, account }: { id: string; account: string }) {
  const { navigate } = useNavigation()
  const [booking, setBooking] = useState<Detail>()
  const [result, setResult] = useState<Payment>()
  const [revision, setRevision] = useState(0)
  const [notice, setNotice] = useState('')
  const [errorText, setErrorText] = useState('')
  const [busy, setBusy] = useState(false)
  const action = useRef<AbortController | null>(null)
  const storage = attemptKey(account, id)
  const [key, setKey] = useState(() => sessionStorage.getItem(storage))
  useEffect(() => {
    function resume() {
      if (document.hidden) return
      setResult(undefined)
      setRevision(value => value + 1)
    }
    window.addEventListener('pageshow', resume)
    document.addEventListener('visibilitychange', resume)
    return () => {
      window.removeEventListener('pageshow', resume)
      document.removeEventListener('visibilitychange', resume)
    }
  }, [])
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
        if (value.attempts.length && value.paymentStatus !== 'Pending' && value.paymentStatus !== 'Unknown') {
          sessionStorage.removeItem(storage)
          setKey(null)
        }
        setResult(value)
        if (Date.now() < stop && (value.paymentStatus === 'Pending' || value.paymentStatus === 'Unknown')) {
          timer = window.setTimeout(() => void refresh(), 3000)
        }
      } catch (error) {
        if (!request.signal.aborted) setErrorText(message(error))
      }
    }
    void detail(id, request.signal).then(value => {
      if (!request.signal.aborted) setBooking(value)
    }).catch(error => { if (!request.signal.aborted) setErrorText(message(error)) })
    void refresh()
    return () => { request.abort(); window.clearTimeout(timer) }
  }, [id, revision, storage])

  async function act(query: boolean) {
    if (action.current) return
    const request = new AbortController()
    action.current = request
    setBusy(true)
    setNotice('')
    setErrorText('')
    try {
      if (query) {
        await reconcile(id, request.signal)
        setNotice('Đã gửi yêu cầu kiểm tra giao dịch.')
      } else {
        const requestKey = key ?? crypto.randomUUID()
        sessionStorage.setItem(storage, requestKey)
        setKey(requestKey)
        const attempt = await startPayment(id, requestKey, request.signal)
        if (request.signal.aborted) return
        if (attempt.checkoutUrl) {
          sessionStorage.setItem(returnKey(account, attempt.reference), id)
          const url = new URL(attempt.checkoutUrl)
          if (url.protocol !== 'https:' && !(url.protocol === 'http:' && ['localhost', '127.0.0.1'].includes(url.hostname))) {
            throw new Error('Invalid checkout URL')
          }
          window.location.assign(url)
          return
        }
      }
    } catch (error) {
      if (!request.signal.aborted) setErrorText(message(error))
    } finally {
      if (!request.signal.aborted) {
        action.current = null
        setBusy(false)
        setRevision(value => value + 1)
      }
    }
  }

  const { waiting: pending, payable } = checkoutState(result, account, id, left)
  const valid = result?.tickets.filter(ticket => ticket.status === 'Valid') ?? []
  return <>
<<<<<<< HEAD
    <header className="bk-heading"><h1>Thanh toán</h1><span className="bk-sandbox">VNPay</span>
=======
    <header className="bk-heading"><h1>Thanh toán</h1>
>>>>>>> main
      {booking && <p><code className="inline-code">{booking.booking.bookingReference}</code></p>}</header>
    {errorText && <p role="alert">{errorText}</p>}
    {notice && <p className="panel" role="status">{notice}</p>}
    {booking && result ? <div className="bk-checkout">
      <div className="bk-stack">
        <article className="bk-box">
          <h2>{routeTitle(booking.booking.journey.routeName)}</h2>
          <BookingJourney booking={booking.booking} />
          {booking.seats.map(seat => <div className="bk-traveller" key={seat.physicalSeatId}>
            <b>{seat.label}</b><span>{seat.travellerName}</span><strong>{money(seat.fareAmountVnd)}</strong>
          </div>)}
        </article>
        <article className="bk-box">
          <h2>Phương thức thanh toán</h2>
          <div className="bk-provider"><img src={logo} alt="" /> <strong>VNPay Sandbox</strong> <JourneyIcon name="check" /></div>
        </article>
        <article className="bk-box bk-log" data-state={result.paymentStatus}>
          <h2>Lịch sử thanh toán</h2>
<<<<<<< HEAD
          <p role="status">{pending ? 'Đang kiểm tra giao dịch…' : label(result.paymentStatus)}</p>
=======
          <p role={result.paymentStatus === 'Failed' ? 'alert' : 'status'}>{pending ? 'Đang kiểm tra giao dịch…' : label(result.paymentStatus)}</p>
>>>>>>> main
          {result.attempts.map(attempt => <p key={attempt.attemptId}>Lượt {attempt.attemptOrdinal} · {label(attempt.status)} · {money(attempt.amountVnd)}</p>)}
          <PaymentNotes refunds={result.refunds} reconciliation={result.reconciliation} />
          {result.bookingStatus === 'Confirmed' && valid.length > 0 && <>
            <h3>Vé đã phát hành</h3>
            {valid.map(ticket => <p key={ticket.ticketCode}><code className="inline-code">{ticket.ticketCode}</code></p>)}
            <button className="outline-button" onClick={() => navigate('my-bookings')}>Đặt chỗ của tôi</button>
          </>}
        </article>
      </div>
      <aside className="bk-pay">
        <h2>Tổng thanh toán</h2><p className="booking-amount tabular-value">{money(booking.booking.totalAmountVnd)}</p>
        {result.bookingStatus === 'Pending' && <HoldTimer left={left} />}
        {result.bookingStatus !== 'Pending' && <p>{label(result.bookingStatus)}</p>}
        {result.bookingStatus === 'Pending' && left > 0 && <p>Còn {Math.max(0, 3 - result.attempts.length)} lượt thanh toán</p>}
        <div className="booking-actions">
          {(result.bookingStatus === 'Expired' || (result.bookingStatus === 'Pending' && !left)) &&
            <button className="primary-button" onClick={() => navigate('home')}>Chọn chuyến khác</button>}
          {payable && <button className="primary-button" disabled={busy || !!errorText} onClick={() => void act(false)}>
            {key ? 'Tiếp tục lượt thanh toán' : result.attempts.length ? 'Thử thanh toán lại' : 'Thanh toán qua VNPay'}
          </button>}
          {pending && <button className="outline-button" disabled={busy} onClick={() => void act(true)}>Kiểm tra lại thanh toán</button>}
          <button className="outline-button" disabled={busy} onClick={() => { setErrorText(''); setNotice(''); setRevision(value => value + 1) }}>Kiểm tra trạng thái</button>
        </div>
      </aside>
<<<<<<< HEAD
    </div> : notice ? <button className="outline-button" onClick={() => { setNotice(''); setRevision(value => value + 1) }}>Tải lại</button>
=======
    </div> : errorText ? <button className="outline-button" onClick={() => { setErrorText(''); setNotice(''); setRevision(value => value + 1) }}>Tải lại</button>
>>>>>>> main
      : <p role="status">Đang kiểm tra giao dịch…</p>}
  </>
}
