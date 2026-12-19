import { Badge, BookingJourney } from './BookingJourney'
import { JourneyIcon } from '../journey/JourneyIcon'
import { useEffect, useState } from 'react'
import { useNavigation } from '../../shared/navigation/navigationContext'
import { useSession } from '../../shared/session/sessionContext'
import { BookingDetail } from './BookingDetail'
import { detail, history, label, message, money, remaining, selectPayment, type Detail, type Page } from './bookingApi'
import './booking.css'

const filters = [
  ['', 'Tất cả'], ['Pending', 'Đang giữ chỗ'], ['Confirmed', 'Đã xác nhận'], ['Closed', 'Đã hủy / Hết hạn'],
]

export function MyBookingsPage() {
  const { navigate } = useNavigation()
  const { user } = useSession()
  const [filter, setFilter] = useState('')
  const [page, setPage] = useState(0)
  const [id, setId] = useState<string>()
  const [list, setList] = useState<Page>()
  const [selected, setSelected] = useState<Detail>()
  const [error, setError] = useState('')
  const [revision, setRevision] = useState(0)
  const reload = () => setRevision(value => value + 1)

  useEffect(() => {
    const request = new AbortController()
    const result = id ? detail(id, request.signal).then(value => { if (!request.signal.aborted) setSelected(value) })
      : history(page, filter, request.signal).then(value => { if (!request.signal.aborted) setList(value) })
    void result.catch(error => { if (!request.signal.aborted) setError(message(error)) })
    return () => request.abort()
  }, [id, page, filter, revision, user?.accountId])

  const booking = selected?.booking
  return <section className="page-section wrap booking-page">
    {id && <button className="back-link" onClick={() => { setId(undefined); setSelected(undefined); setError('') }}><JourneyIcon name="arrowLeft" /> Về danh sách</button>}
    <header className="bk-heading">
      <h1>{id ? 'Chi tiết đặt chỗ' : 'Đặt chỗ của tôi'}</h1>
      {id && booking && <p><code className="inline-code">{booking.bookingReference}</code> · {label(booking.bookingStatus)}</p>}
      {!id && list && <p>{list.totalItems} đặt chỗ</p>}
    </header>
    {!id && <div className="bk-filters" aria-label="Lọc theo trạng thái">
      {filters.map(([value, title]) => <button key={value} type="button"
        className={filter === value ? 'primary-button' : 'outline-button'} aria-pressed={filter === value}
        onClick={() => { if (filter !== value) { setList(undefined); setError(''); setPage(0); setFilter(value) } }}>{title}</button>)}
    </div>}
    {error ? <div role="alert" className="panel"><p>{error}</p>
      <button className="outline-button" onClick={() => { setError(''); reload() }}>Tải lại</button></div>
      : id ? selected && booking ? <>
        {user && booking.bookingStatus === 'Pending' && remaining(booking.expiresAt, selected.serverTime) > 0 &&
          <button className="primary-button" onClick={() => {
            selectPayment(user.accountId, id)
            navigate('payment')
          }}>Tiếp tục thanh toán</button>}
        <BookingDetail key={id} data={selected} reload={reload} />
      </> : <p role="status">Đang tải chi tiết…</p>
        : list ? <>
          <div className="bk-list">{list.items.map(item => <article className="bk-row" key={item.bookingId}>
            <div>
              <header><h2>{item.journey.routeName}</h2>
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
          {list.items.length === 0 && <p className="empty-state">Chưa có đặt chỗ phù hợp.</p>}
          {(page > 0 || list.totalItems > 20) && <div className="booking-actions" aria-label="Phân trang">
            <button className="outline-button" disabled={page === 0} onClick={() => { setList(undefined); setPage(page - 1) }}>Trang trước</button>
            <span>Trang {page + 1}</span>
            <button className="outline-button" disabled={(page + 1) * 20 >= list.totalItems}
              onClick={() => { setList(undefined); setPage(page + 1) }}>Trang sau</button>
          </div>}
        </> : <p role="status">Đang tải lịch sử…</p>}
  </section>
}
