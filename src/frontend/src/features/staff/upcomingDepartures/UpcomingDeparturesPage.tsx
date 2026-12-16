import { useEffect, useRef, useState, type FormEvent } from 'react'
import { ApiClientError, isAbortError } from '../../../shared/api/httpClient'
import { getUpcomingDepartures, validateFilters, vietnamToday, type TripStatus, type UpcomingFilters, type UpcomingResponse } from './upcomingDeparturesApi'
import './upcomingDepartures.css'

type View = { kind: 'loading' } | { kind: 'ready'; data: UpcomingResponse } | { kind: 'error'; message: string } | { kind: 'unauthorized'; status: 401 | 403 }
type RouteOption = { routeId: string; routeCode: string; routeName: string }
export type UpcomingDeparturesPageProps = {
  onSelectTrip?: (tripId: string) => void
  onAccessLost?: (status: 401 | 403) => void
}

const statusLabels: Record<TripStatus, string> = {
  Scheduled: 'Đã lên lịch', Departed: 'Đã khởi hành', Completed: 'Đã hoàn thành', Cancelled: 'Đã hủy',
}
const count = (available: boolean, value: number | null) => available ? String(value) : 'Chưa có dữ liệu vé'
const departure = (instant: string) => new Intl.DateTimeFormat('vi-VN', {
  timeZone: 'Asia/Ho_Chi_Minh', dateStyle: 'short', timeStyle: 'short', hourCycle: 'h23',
}).format(new Date(instant))
function errorMessage(error: unknown): string {
  if (error instanceof ApiClientError) {
    if (error.status === 400 || error.status === 422) return 'Bộ lọc chưa hợp lệ. Hãy kiểm tra lại ngày, tuyến và trạng thái.'
    if (error.status === 503) return 'Không thể tải dữ liệu khởi hành. Hãy thử lại.'
    if (error.kind === 'network') return 'Không thể kết nối dịch vụ. Hãy thử lại.'
    return 'Không thể hoàn tất yêu cầu. Hãy thử lại.'
  }
  return 'Không thể kết nối dịch vụ. Hãy thử lại.'
}

export function UpcomingDeparturesPage({ onSelectTrip, onAccessLost }: UpcomingDeparturesPageProps) {
  const [draft, setDraft] = useState<UpcomingFilters>(() => {
    const today = vietnamToday()
    return { fromDate: today, toDate: today, routeId: null, status: null }
  })
  const [submitted, setSubmitted] = useState<UpcomingFilters>(draft)
  const [view, setView] = useState<View>({ kind: 'loading' })
  const [routeOptions, setRouteOptions] = useState<RouteOption[]>([])
  const [selectedTripId, setSelectedTripId] = useState<string | null>(null)
  const [formError, setFormError] = useState<string | null>(null)
  const [refresh, setRefresh] = useState(0)
  const accessLost = useRef(onAccessLost)
  useEffect(() => { accessLost.current = onAccessLost }, [onAccessLost])

  useEffect(() => {
    const controller = new AbortController()
    let active = true
    getUpcomingDepartures(submitted, controller.signal).then(data => {
      if (!active) return
      setView({ kind: 'ready', data })
      setRouteOptions(previous => {
        const known = new Map(previous.map(option => [option.routeId, option]))
        data.items.forEach(row => known.set(row.route.routeId, row.route))
        return [...known.values()]
      })
    }).catch(error => {
      if (!active || isAbortError(error)) return
      if (error instanceof ApiClientError && (error.status === 401 || error.status === 403)) {
        setSelectedTripId(null)
        setRouteOptions([])
        setDraft(previous => ({ ...previous, routeId: null }))
        setView({ kind: 'unauthorized', status: error.status })
        accessLost.current?.(error.status)
      } else setView({ kind: 'error', message: errorMessage(error) })
    })
    return () => { active = false; controller.abort() }
  }, [submitted, refresh])

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const next = { ...draft, routeId: draft.routeId?.trim().toLowerCase() || null }
    const invalid = validateFilters(next)
    if (invalid) { setFormError(invalid); return }
    setFormError(null)
    setSelectedTripId(null)
    setView({ kind: 'loading' })
    setSubmitted(next)
  }

  function retry() {
    setSelectedTripId(null)
    setView({ kind: 'loading' })
    setRefresh(previous => previous + 1)
  }

  function select(tripId: string) {
    if (view.kind !== 'ready' || !view.data.items.some(item => item.tripId === tripId)) return
    setSelectedTripId(tripId)
    onSelectTrip?.(tripId)
  }

  return <section className="staff-departures" aria-labelledby="staff-departures-title">
    <div className="staff-departures-heading">
      <div><p className="staff-departures-kicker">VẬN HÀNH · STAFF</p><h1 id="staff-departures-title">Chuyến sắp khởi hành</h1>
        <p>Danh sách theo giờ rời điểm dừng đầu tiên tại Việt Nam. Trạng thái chuyến được giữ nguyên theo dữ liệu hệ thống.</p></div>
      <span className="staff-departures-zone">Múi giờ: Việt Nam (UTC+7)</span>
    </div>

    <form className="staff-departures-filters" onSubmit={submit} noValidate>
      <div><label htmlFor="s01-from">Từ ngày</label><input id="s01-from" type="date" required value={draft.fromDate}
        onChange={event => setDraft({ ...draft, fromDate: event.target.value })}/></div>
      <div><label htmlFor="s01-to">Đến ngày</label><input id="s01-to" type="date" required value={draft.toDate}
        onChange={event => setDraft({ ...draft, toDate: event.target.value })}/></div>
      <div><label htmlFor="s01-route">Tuyến (UUID)</label><input id="s01-route" type="text" list="s01-known-routes"
        placeholder="Nhập mã UUID của tuyến" value={draft.routeId ?? ''}
        onChange={event => setDraft({ ...draft, routeId: event.target.value || null })}/>
        <datalist id="s01-known-routes">{routeOptions.map(route =>
          <option key={route.routeId} value={route.routeId} label={`${route.routeCode} · ${route.routeName}`}/>)}</datalist></div>
      <div><label htmlFor="s01-status">Trạng thái chuyến</label><select id="s01-status" value={draft.status ?? ''}
        onChange={event => setDraft({ ...draft, status: event.target.value ? event.target.value as TripStatus : null })}>
        <option value="">Tất cả trạng thái</option>{(Object.keys(statusLabels) as TripStatus[]).map(status =>
          <option key={status} value={status}>{statusLabels[status]}</option>)}</select></div>
      <button type="submit">Áp dụng bộ lọc</button>
      <p className="staff-departures-hint">Tối đa 7 ngày tính cả ngày đầu và cuối. Gợi ý tuyến chỉ gồm tuyến đã xuất hiện trong kết quả API.</p>
      {formError && <p className="staff-departures-form-error" role="alert">{formError}</p>}
    </form>

    <div className="staff-departures-results">
      {view.kind === 'loading' && <div className="staff-departures-state" role="status">Đang tải danh sách chuyến…</div>}
      {view.kind === 'error' && <div className="staff-departures-state" role="alert"><h2>Không tải được danh sách</h2><p>{view.message}</p><button onClick={retry}>Thử lại</button></div>}
      {view.kind === 'unauthorized' && <div className="staff-departures-state" role="alert">
        <h2>{view.status === 401 ? 'Phiên Staff không còn hiệu lực' : 'Tài khoản không có quyền Staff'}</h2>
        <p>{view.status === 401 ? 'Vui lòng đăng nhập lại bằng tài khoản Staff.' : 'Vui lòng dùng tài khoản Staff được cấp quyền.'}</p>
        <button onClick={retry}>Thử lại</button></div>}
      {view.kind === 'ready' && <>
        <div className="staff-departures-summary"><p>{view.data.items.length} chuyến · {departure(view.data.serverTime)} (giờ hệ thống)</p><button onClick={retry}>Làm mới</button></div>
        {view.data.items.length === 0 ? <div className="staff-departures-state"><h2>Không có chuyến phù hợp</h2><p>Hãy đổi bộ lọc hoặc làm mới danh sách.</p><button onClick={retry}>Thử lại</button></div>
          : <div className="staff-departures-list">{view.data.items.map(item => <article className="staff-departures-trip" key={item.tripId}>
            <div className="staff-departures-trip-heading"><div><span className="staff-departures-status" data-status={item.status}>{statusLabels[item.status]}</span>
              <h2>{item.route.routeName}</h2><p>{item.route.routeCode} · {item.route.routeId}</p></div>
              <div className="staff-departures-trip-time"><small>Khởi hành tại điểm đầu</small><strong>{departure(item.firstStopDepartureTime)}</strong></div></div>
            <dl className="staff-departures-facts">
              <div><dt>Mã chuyến</dt><dd>{item.tripCode ?? 'Chưa có mã chuyến'}</dd></div>
              <div><dt>Trip ID</dt><dd className="staff-departures-id">{item.tripId}</dd></div>
              <div><dt>Xe được phân công</dt><dd>{item.vehicle.vehicleCode}</dd><dd>{item.vehicle.licensePlate}</dd></div>
              <div><dt>Vé đã phát hành</dt><dd>{count(item.ticketStatisticsAvailable, item.confirmedIssuedTicketCount)}</dd></div>
              <div><dt>Vé đã check-in</dt><dd>{count(item.ticketStatisticsAvailable, item.checkedInTicketCount)}</dd></div>
            </dl>
            <button className="staff-departures-select" onClick={() => select(item.tripId)}>Chọn chuyến</button>
          </article>)}</div>}
        {selectedTripId && <p className="staff-departures-selection" role="status">Đã chọn Trip ID: {selectedTripId}</p>}
      </>}
    </div>
  </section>
}
