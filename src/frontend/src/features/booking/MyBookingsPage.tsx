import { Badge, BookingJourney } from './BookingJourney'
import { JourneyIcon } from '../journey/JourneyIcon'
import { useCallback, useEffect, useState } from 'react'
import { useSession } from '../../shared/session/sessionContext'
import { BookingDetail } from './BookingDetail'
import { routeTitle, detail, history, message, money, remaining, returnKey, returnedBooking, type Detail, type Page } from './bookingApi'
import './booking.css'

const filters = [
  ['', 'Tất cả'], ['Pending', 'Đang giữ chỗ'], ['Confirmed', 'Đã xác nhận'], ['Closed', 'Đã hủy / Hết hạn'],
]

export function MyBookingsPage() {
  const [reference, setReference] = useState(() => new URLSearchParams(location.search).get('paymentRef'))
  const { user } = useSession()
  const [filter, setFilter] = useState('')
  const [page, setPage] = useState(0)
  const [id, setId] = useState<string>()
  const [list, setList] = useState<Page>()
  const [selected, setSelected] = useState<Detail>()
  const [error, setError] = useState('')
  const [revision, setRevision] = useState(0)
  const reload = useCallback(() => setRevision(value => value + 1), [])

  useEffect(() => {
    const request = new AbortController()
    async function load() {
      if (!user) return
      if (reference && !id) {
        const target = await returnedBooking(user.accountId, reference, request.signal)
        if (!request.signal.aborted) {
          sessionStorage.removeItem(returnKey(user.accountId, reference))
          setId(target)
          window.history.replaceState(null, '', location.pathname + '#my-bookings')
        }
      } else if (id) {
        const value = await detail(id, request.signal)
        if (!request.signal.aborted) setSelected(value)
      } else {
        const value = await history(page, filter, request.signal)
        if (!request.signal.aborted) setList(value)
      }
    }
    void load().catch(error => { if (!request.signal.aborted) setError(message(error)) })
    return () => request.abort()
  }, [id, page, filter, revision, user, reference])

  const showingDetail = Boolean(id || reference)
  function back() {
    if (reference) window.history.replaceState(null, '', location.pathname + '#my-bookings')
    setReference(null)
    setId(undefined)
    setSelected(undefined)
    setError('')
  }

  return <section className="page-section wrap booking-page">
    {showingDetail && <button className="back-link" onClick={back}><JourneyIcon name="arrowLeft" /> Đặt chỗ của tôi</button>}
    {!showingDetail && <header className="bk-heading">
      <h1>Đặt chỗ của tôi</h1>
      {list && <p>{list.totalItems} đặt chỗ</p>}
    </header>}
    {!showingDetail && <div className="bk-filters" aria-label="Lọc theo trạng thái">
      {filters.map(([value, title]) => <button key={value} type="button"
        aria-pressed={filter === value}
        onClick={() => { if (filter !== value) { setList(undefined); setError(''); setPage(0); setFilter(value) } }}>{title}</button>)}
    </div>}
    {error ? <div role="alert" className="booking-alert"><p>{error}</p>
      <button className="outline-button" onClick={() => { setError(''); reload() }}>Tải lại</button></div>
      : showingDetail ? selected && id ? <BookingDetail key={id} returned={Boolean(reference)} data={selected} reload={reload} />
        : <p role="status">Đang tải chi tiết…</p>
        : list ? <>
          <div className="bk-list">{list.items.map(item => <article className="bk-row" key={item.bookingId}>
            <div>
              <header><h2>{routeTitle(item.journey.routeName)}</h2>
                <Badge status={item.bookingStatus === 'Pending' && !remaining(item.expiresAt, list.serverTime) ? 'Expired' : item.bookingStatus} />
              </header>
              <BookingJourney booking={item} />
              <code>{item.bookingReference}</code>
            </div>
            <div className="bk-stub">
              <span><JourneyIcon name="seat" /> {item.seatCount} ghế</span>
              <strong>{money(item.totalAmountVnd)}</strong>
            <button className="outline-button" aria-label={'Xem chi tiết ' + item.bookingReference}
              onClick={() => { setId(item.bookingId); setSelected(undefined) }}>Xem chi tiết</button></div>
          </article>)}</div>
          {list.items.length === 0 && <p className="booking-empty" role="status">Chưa có đặt chỗ phù hợp.</p>}
          {(page > 0 || list.totalItems > 20) && <div className="booking-actions" aria-label="Phân trang">
            <button className="outline-button" disabled={page === 0} onClick={() => { setList(undefined); setPage(page - 1) }}>Trang trước</button>
            <span>Trang {page + 1}</span>
            <button className="outline-button" disabled={(page + 1) * 20 >= list.totalItems}
              onClick={() => { setList(undefined); setPage(page + 1) }}>Trang sau</button>
          </div>}
        </> : <p role="status">Đang tải lịch sử…</p>}
  </section>
}
