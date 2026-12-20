import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react'
import { ApiClientError, isAbortError } from '../../../shared/api/httpClient'
import { getUpcomingDepartures, validateFilters, vietnamToday, type TripStatus, type UpcomingFilters, type UpcomingResponse } from './upcomingDeparturesApi'
import './upcomingDepartures.css'

type View = { kind: 'loading' } | { kind: 'ready'; data: UpcomingResponse } | { kind: 'error'; message: string } | { kind: 'unauthorized'; status: 401 | 403 }
type RouteOption = { routeId: string; routeCode: string; routeName: string }
type RouteSuggestions = { fromDate: string; toDate: string; options: RouteOption[]; error: boolean }

const routeLabel = (route: RouteOption) => `${route.routeCode} · ${route.routeName}`
const searchable = (value: string) => value.normalize('NFD').replace(/\p{Diacritic}/gu, '').toLowerCase().replace(/đ/g, 'd').trim()
export type UpcomingDeparturesPageProps = {
  onSelectTrip?: (tripId: string) => void
  onOpenTripStatus?: (tripId: string) => void
  /** Opens S03 check-in on the selected Trip. */
  onOpenCheckIn?: (tripId: string) => void
  onAccessLost?: (status: 401 | 403) => void
}

const statusLabels: Record<TripStatus, string> = {
  Scheduled: 'Đã lên lịch', Departed: 'Đã khởi hành', Completed: 'Đã hoàn thành', Cancelled: 'Đã hủy',
}
const count = (available: boolean, value: number | null) => available ? String(value) : 'Chưa có dữ liệu vé'
const departure = (instant: string) => new Intl.DateTimeFormat('vi-VN', {
  timeZone: 'Asia/Ho_Chi_Minh', dateStyle: 'short', timeStyle: 'short', hourCycle: 'h23',
}).format(new Date(instant))
const departureTime = new Intl.DateTimeFormat('vi-VN', {
  timeZone: 'Asia/Ho_Chi_Minh', hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
})
const departureDate = new Intl.DateTimeFormat('vi-VN', {
  timeZone: 'Asia/Ho_Chi_Minh', day: '2-digit', month: '2-digit', year: 'numeric',
})
function errorMessage(error: unknown): string {
  if (error instanceof ApiClientError) {
    if (error.status === 400 || error.status === 422) return 'Bộ lọc chưa hợp lệ. Hãy kiểm tra lại ngày, tuyến và trạng thái.'
    if (error.status === 503) return 'Không thể tải dữ liệu khởi hành. Hãy thử lại.'
    if (error.kind === 'network') return 'Không thể kết nối dịch vụ. Hãy thử lại.'
    return 'Không thể hoàn tất yêu cầu. Hãy thử lại.'
  }
  return 'Không thể kết nối dịch vụ. Hãy thử lại.'
}

export function UpcomingDeparturesPage({ onSelectTrip, onOpenTripStatus, onOpenCheckIn, onAccessLost }: UpcomingDeparturesPageProps) {
  const [draft, setDraft] = useState<UpcomingFilters>(() => {
    const today = vietnamToday()
    return { fromDate: today, toDate: today, routeId: null, status: null }
  })
  const [submitted, setSubmitted] = useState<UpcomingFilters>(draft)
  const [view, setView] = useState<View>({ kind: 'loading' })
  const [routeQuery, setRouteQuery] = useState('')
  const [suggestions, setSuggestions] = useState<RouteSuggestions | null>(null)
  const [selectedTripId, setSelectedTripId] = useState<string | null>(null)
  const [formError, setFormError] = useState<string | null>(null)
  const [refresh, setRefresh] = useState(0)
  const accessLost = useRef(onAccessLost)
  const denied = useRef(false)
  useEffect(() => { accessLost.current = onAccessLost }, [onAccessLost])
  const loseAccess = useCallback((status: 401 | 403) => {
    if (denied.current) return
    denied.current = true
    setSelectedTripId(null)
    setSuggestions(null)
    setRouteQuery('')
    setDraft(previous => ({ ...previous, routeId: null }))
    setView({ kind: 'unauthorized', status })
    accessLost.current?.(status)
  }, [])

  const { fromDate, toDate } = draft
  useEffect(() => {
    const filters = { fromDate, toDate, routeId: null, status: null }
    if (denied.current || validateFilters(filters)) return
    const controller = new AbortController()
    getUpcomingDepartures(filters, controller.signal).then(data => {
      if (controller.signal.aborted || denied.current) return
      const routes = new Map(data.items.map(row => [row.route.routeId, row.route]))
      setSuggestions({ fromDate, toDate, options: [...routes.values()], error: false })
      setDraft(previous => previous.routeId && !routes.has(previous.routeId) ? { ...previous, routeId: null } : previous)
    }).catch(error => {
      if (controller.signal.aborted || denied.current || isAbortError(error)) return
      if (error instanceof ApiClientError && (error.status === 401 || error.status === 403)) {
        loseAccess(error.status)
      } else {
        setSuggestions({ fromDate, toDate, options: [], error: true })
        setDraft(previous => ({ ...previous, routeId: null }))
      }
    })
    return () => controller.abort()
  }, [fromDate, toDate, refresh, loseAccess])

  const currentSuggestions = suggestions?.fromDate === fromDate && suggestions.toDate === toDate ? suggestions : null
  const routeOptions = currentSuggestions?.options.filter(route => searchable(routeLabel(route)).includes(searchable(routeQuery))) ?? []
  const selectedTrip = view.kind === 'ready' ? view.data.items.find(item => item.tripId === selectedTripId) : undefined

  useEffect(() => {
    if (denied.current) return
    const controller = new AbortController()
    let active = true
    getUpcomingDepartures(submitted, controller.signal).then(data => {
      if (!active || denied.current) return
      setView({ kind: 'ready', data })
    }).catch(error => {
      if (!active || denied.current || isAbortError(error)) return
      if (error instanceof ApiClientError && (error.status === 401 || error.status === 403)) {
        loseAccess(error.status)
      } else setView({ kind: 'error', message: errorMessage(error) })
    })
    return () => { active = false; controller.abort() }
  }, [submitted, refresh, loseAccess])

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (denied.current) return
    if (routeQuery.trim() && !draft.routeId) {
      setFormError('Hãy chọn một tuyến trong danh sách hoặc chọn Tất cả tuyến.')
      return
    }
    const next = { ...draft }
    const invalid = validateFilters(next)
    if (invalid) { setFormError(invalid); return }
    setFormError(null)
    setSelectedTripId(null)
    setView({ kind: 'loading' })
    setSubmitted(next)
  }

  function retry() {
    if (denied.current) setSubmitted(previous => ({ ...previous, routeId: null }))
    denied.current = false
    setSelectedTripId(null)
    setView({ kind: 'loading' })
    setRefresh(previous => previous + 1)
  }

  function changeDate(field: 'fromDate' | 'toDate', value: string) {
    setDraft(previous => ({ ...previous, [field]: value, routeId: null }))
    setRouteQuery('')
    setSuggestions(null)
  }

  function select(tripId: string) {
    if (view.kind !== 'ready' || !view.data.items.some(item => item.tripId === tripId)) return
    setSelectedTripId(tripId)
    onSelectTrip?.(tripId)
  }

  return <section className="staff-departures" aria-labelledby="staff-departures-title">
    <div className="staff-departures-heading">
      <div><h1 id="staff-departures-title">Chuyến sắp khởi hành</h1>
        <p>Danh sách theo giờ rời điểm dừng đầu tiên.</p></div>
      <span className="staff-departures-zone">Múi giờ: Việt Nam (UTC+7)</span>
    </div>

    <form className="staff-departures-filters" onSubmit={submit} noValidate>
      <div><label htmlFor="s01-from">Từ ngày</label><input id="s01-from" type="date" required value={draft.fromDate}
        onChange={event => changeDate('fromDate', event.target.value)}/></div>
      <div><label htmlFor="s01-to">Đến ngày</label><input id="s01-to" type="date" required value={draft.toDate}
        onChange={event => changeDate('toDate', event.target.value)}/></div>
      <div className="staff-departures-route-picker">
        <div>
          <label htmlFor="s01-route-search">Tìm tuyến</label>
          <input id="s01-route-search" type="search" placeholder="Tên hoặc mã tuyến" value={routeQuery}
            disabled={view.kind === 'unauthorized'}
            onChange={event => {
              setRouteQuery(event.target.value)
              setDraft(previous => ({ ...previous, routeId: null }))
            }}/>
        </div>
        <div>
          <label htmlFor="s01-route">Chọn tuyến</label>
          <select id="s01-route" value={draft.routeId ?? (routeQuery.trim() ? 'pending' : '')}
            disabled={view.kind === 'unauthorized'}
            onChange={event => {
              setDraft(previous => ({ ...previous, routeId: event.target.value || null }))
              setRouteQuery('')
            }}>
            <option value="">Tất cả tuyến</option>
            {routeQuery.trim() && <option value="pending" disabled>Chọn kết quả tìm kiếm</option>}
            {routeOptions.map(route => <option key={route.routeId} value={route.routeId}>{routeLabel(route)}</option>)}
          </select>
        </div>
        {currentSuggestions?.error && <small>Không tải được gợi ý tuyến. Hãy làm mới để thử lại.</small>}
        {!currentSuggestions && !validateFilters({ fromDate, toDate, routeId: null, status: null }) && view.kind !== 'unauthorized'
          && <small>Đang tải gợi ý tuyến…</small>}
        {currentSuggestions && !currentSuggestions.error && routeOptions.length === 0 && <small>Không có tuyến phù hợp.</small>}
      </div>
      <div className="staff-departures-status-filter"><label htmlFor="s01-status">Trạng thái chuyến</label><select id="s01-status" value={draft.status ?? ''}
        onChange={event => setDraft({ ...draft, status: event.target.value ? event.target.value as TripStatus : null })}>
        <option value="">Tất cả trạng thái</option>{(Object.keys(statusLabels) as TripStatus[]).map(status =>
          <option key={status} value={status}>{statusLabels[status]}</option>)}</select></div>
      <button type="submit">Áp dụng bộ lọc</button>
      <p className="staff-departures-hint">Tối đa 7 ngày tính cả ngày đầu và cuối. Gợi ý gồm các tuyến có chuyến trong khoảng ngày đã chọn, với mọi trạng thái.</p>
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
        <div className="staff-departures-summary"><p><strong>{view.data.items.length} chuyến</strong> <span>Cập nhật lúc {departure(view.data.serverTime)} (giờ hệ thống)</span></p><button onClick={retry}>Làm mới</button></div>
        {selectedTrip && <div className="staff-departures-selection">
          <div role="status">
            <strong className="staff-departures-selection-label"><span aria-hidden="true">✓ </span>Đã chọn chuyến</strong>
            <p><strong>{selectedTrip.tripCode ?? 'Chưa có mã chuyến'}</strong> · {selectedTrip.route.routeName} · <strong>{departure(selectedTrip.firstStopDepartureTime)}</strong> (giờ Việt Nam)</p>
            <p className="staff-departures-selection-meta">{selectedTrip.vehicle.vehicleCode} · {selectedTrip.vehicle.licensePlate} · {statusLabels[selectedTrip.status]}</p>
          </div>
          {(onOpenCheckIn || onOpenTripStatus) && <div className="staff-departures-selection-actions">
            {onOpenCheckIn && <button type="button" onClick={() => onOpenCheckIn(selectedTrip.tripId)}>Soát vé chuyến này</button>}
            {onOpenTripStatus && <button type="button" onClick={() => onOpenTripStatus(selectedTrip.tripId)}>Cập nhật trạng thái</button>}
          </div>}
        </div>}
        {view.data.items.length === 0 ? <div className="staff-departures-state"><h2>Không có chuyến phù hợp</h2><p>Hãy đổi bộ lọc hoặc làm mới danh sách.</p><button onClick={retry}>Thử lại</button></div>
          : <div className="staff-departures-list">
            <div className="staff-departures-columns" aria-hidden="true">
              <span>Giờ khởi hành</span><span>Mã chuyến</span><span>Tuyến</span><span>Xe được phân công</span><span>Trạng thái</span><span>Chọn chuyến</span>
            </div>
            {view.data.items.map(item => <article className="staff-departures-trip" data-selected={item.tripId === selectedTripId} key={item.tripId}>
              <div className="staff-departures-trip-time">
                <span className="staff-departures-field-label">Khởi hành tại điểm đầu</span>
                <time dateTime={item.firstStopDepartureTime}><strong>{departureTime.format(new Date(item.firstStopDepartureTime))}</strong><span>{departureDate.format(new Date(item.firstStopDepartureTime))}</span></time>
              </div>
              <div className="staff-departures-trip-code"><span className="staff-departures-field-label">Mã chuyến</span><strong>{item.tripCode ?? 'Chưa có mã chuyến'}</strong></div>
              <div className="staff-departures-trip-route"><span className="staff-departures-field-label">Tuyến</span><h2>{item.route.routeName}</h2><span>{item.route.routeCode}</span></div>
              <div className="staff-departures-trip-vehicle"><span className="staff-departures-field-label">Xe được phân công</span><strong>{item.vehicle.vehicleCode}</strong><span>{item.vehicle.licensePlate}</span></div>
              <div className="staff-departures-trip-status"><span className="staff-departures-field-label">Trạng thái chuyến</span><span className="staff-departures-status" data-status={item.status}>{statusLabels[item.status]}</span></div>
              <button className="staff-departures-select" aria-pressed={item.tripId === selectedTripId} onClick={() => select(item.tripId)}>{item.tripId === selectedTripId ? '✓ Đã chọn' : 'Chọn chuyến'}</button>
              <dl className="staff-departures-facts">
                <div><dt>Vé đã phát hành</dt><dd>{count(item.ticketStatisticsAvailable, item.confirmedIssuedTicketCount)}</dd></div>
                <div><dt>Vé đã check-in</dt><dd>{count(item.ticketStatisticsAvailable, item.checkedInTicketCount)}</dd></div>
              </dl>
              <dl className="staff-departures-identifiers">
                <div><dt>Trip ID</dt><dd>{item.tripId}</dd></div>
                <div><dt>Route ID</dt><dd>{item.route.routeId}</dd></div>
              </dl>
            </article>)}
          </div>}
      </>}
    </div>
  </section>
}
