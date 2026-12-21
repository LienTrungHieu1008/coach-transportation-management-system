import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react'
import { ApiClientError, isAbortError } from '../../../shared/api/httpClient'
import { getUpcomingDepartures, validateFilters, vietnamToday, type TripStatus, type UpcomingFilters, type UpcomingResponse, type UpcomingItem } from './upcomingDeparturesApi'
import './upcomingDepartures.css'

type View = { kind: 'loading' } | { kind: 'ready'; data: UpcomingResponse } | { kind: 'error'; message: string } | { kind: 'unauthorized'; status: 401 | 403 }
type RouteOption = { routeId: string; routeCode: string; routeName: string }
type RouteSuggestions = { fromDate: string; toDate: string; options: RouteOption[]; error: boolean }

const routeLabel = (route: RouteOption) => `${route.routeCode} · ${route.routeName}`
const searchable = (value: string) => value.normalize('NFD').replace(/\p{Diacritic}/gu, '').toLowerCase().replace(/đ/g, 'd').trim()

export type UpcomingDeparturesPageProps = {
  onSelectTrip?: (tripId: string) => void
  onPickTrip?: (trip: UpcomingItem) => void
  onClearTrip?: () => void
  onOpenCheckIn?: (trip: UpcomingItem) => void
  initialTrip?: UpcomingItem | null
  initialTripId?: string | null
  picker?: boolean
  refreshVersion?: number
  onOpenTripStatus?: (tripId: string, trip: UpcomingItem) => void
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

export function UpcomingDeparturesPage({ onSelectTrip, onPickTrip, onClearTrip, onOpenCheckIn, onOpenTripStatus, onAccessLost, initialTrip, initialTripId, picker = false, refreshVersion = 0 }: UpcomingDeparturesPageProps) {
  const [draft, setDraft] = useState<UpcomingFilters>(() => {
    const today = initialTrip ? vietnamToday(new Date(initialTrip.firstStopDepartureTime)) : vietnamToday()
    return { fromDate: today, toDate: today, routeId: null, status: null }
  })
  const [submitted, setSubmitted] = useState<UpcomingFilters>(draft)
  const [view, setView] = useState<View>({ kind: 'loading' })
  const [routeQuery, setRouteQuery] = useState('')
  const [suggestions, setSuggestions] = useState<RouteSuggestions | null>(null)
  const [selectedTripId, setSelectedTripId] = useState<string | null>(initialTrip?.tripId ?? initialTripId ?? null)
  const selectionRef = useRef(selectedTripId)
  const selectionListed = useRef(Boolean(initialTrip))
  const [outsideStatusFilter, setOutsideStatusFilter] = useState<UpcomingItem | null>(null)
  const retainedSelection = useRef<string | null>(null)
  const clearCallback = useRef(onClearTrip)
  useEffect(() => { clearCallback.current = onClearTrip }, [onClearTrip])
  const clearSelection = useCallback(() => {
    selectionRef.current = null
    selectionListed.current = false
    retainedSelection.current = null
    setOutsideStatusFilter(null)
    setSelectedTripId(null)
    clearCallback.current?.()
  }, [])
  // After Staff clears a selection, keyboard focus returns to that Trip's button in the expanded list.
  const listRef = useRef<HTMLDivElement>(null)
  const applyFiltersRef = useRef<HTMLButtonElement>(null)
  const focusAfterClear = useRef<string | null>(null)
  const deselect = () => {
    focusAfterClear.current = selectedTripId
    clearSelection()
  }
  useEffect(() => {
    const tripId = focusAfterClear.current
    if (selectedTripId || !tripId) return
    focusAfterClear.current = null
    const target = listRef.current?.querySelector<HTMLButtonElement>(`[data-trip-id="${tripId}"] .staff-departures-select`)
      ?? listRef.current?.querySelector<HTMLButtonElement>('.staff-departures-select')
      ?? applyFiltersRef.current
    target?.focus()
  }, [selectedTripId])
  const [formError, setFormError] = useState<string | null>(null)
  const [refresh, setRefresh] = useState(0)
  const previousRequest = useRef({ submitted, refresh, refreshVersion })
  const accessLost = useRef(onAccessLost)
  const denied = useRef(false)
  useEffect(() => { accessLost.current = onAccessLost }, [onAccessLost])
  const loseAccess = useCallback((status: 401 | 403) => {
    if (denied.current) return
    denied.current = true
    clearSelection()
    setSuggestions(null)
    setRouteQuery('')
    setDraft(previous => ({ ...previous, routeId: null }))
    setView({ kind: 'unauthorized', status })
    accessLost.current?.(status)
  }, [clearSelection])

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
  const visibleItems = view.kind === 'ready' ? [...view.data.items].sort((a, b) => Date.parse(a.firstStopDepartureTime) - Date.parse(b.firstStopDepartureTime)) : []
  const selectedTrip = visibleItems.find(item => item.tripId === selectedTripId)
    ?? (outsideStatusFilter?.tripId === selectedTripId ? outsideStatusFilter : undefined)
  // While a Trip is selected only that Trip is listed; clearing the selection shows the filtered list again.
  const listedItems = selectedTrip ? [selectedTrip] : visibleItems
  const tripCount = outsideStatusFilter && selectedTrip?.tripId === outsideStatusFilter.tripId
    ? '1 chuyến đang chọn ngoài bộ lọc'
    : selectedTrip ? `Hiển thị 1/${visibleItems.length} chuyến` : `${visibleItems.length} chuyến`

  useEffect(() => {
    if (denied.current) return
    const previous = previousRequest.current
    const afterWrite = refreshVersion !== previous.refreshVersion
      && submitted === previous.submitted && refresh === previous.refresh
    previousRequest.current = { submitted, refresh, refreshVersion }
    const controller = new AbortController()
    let active = true
    let verifyingSelection = false
    const requestedSelection = selectionRef.current
    if (afterWrite && picker && submitted.status && requestedSelection) {
      retainedSelection.current = requestedSelection
    }
    getUpcomingDepartures(submitted, controller.signal).then(async data => {
      if (!active || denied.current) return
      setView({ kind: 'ready', data })
      if (selectionRef.current) {
        if (data.items.some(item => item.tripId === selectionRef.current)) {
          selectionListed.current = true
          retainedSelection.current = null
          setOutsideStatusFilter(null)
        } else if (selectionListed.current) {
          const canRetain = picker && submitted.status && requestedSelection === selectionRef.current
            && retainedSelection.current === requestedSelection
          if (!canRetain) {
            clearSelection()
            return
          }
          // The successful write may have moved the trip outside the current status filter.
          // Verify that Staff can still read it without that filter before retaining it.
          verifyingSelection = true
          const unfiltered = await getUpcomingDepartures({ ...submitted, status: null }, controller.signal)
          if (!active || denied.current || selectionRef.current !== requestedSelection) return
          const trip = unfiltered.items.find(item => item.tripId === requestedSelection)
          if (trip && trip.status !== submitted.status) {
            retainedSelection.current = trip.tripId
            setOutsideStatusFilter(trip)
          } else clearSelection()
        }
      }
    }).catch(error => {
      if (!active || denied.current || isAbortError(error)) return
      if (error instanceof ApiClientError && (error.status === 401 || error.status === 403)) {
        loseAccess(error.status)
      } else {
        if (verifyingSelection && selectionRef.current !== requestedSelection) return
        if (error instanceof ApiClientError && error.status === 404 && selectionRef.current === requestedSelection) clearSelection()
        setView({ kind: 'error', message: errorMessage(error) })
      }
    })
    return () => { active = false; controller.abort() }
  }, [submitted, refresh, refreshVersion, picker, loseAccess, clearSelection])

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
    retainedSelection.current = null
    setOutsideStatusFilter(null)
    setView({ kind: 'loading' })
    setSubmitted(next)
  }

  function retry() {
    if (denied.current) setSubmitted(previous => ({ ...previous, routeId: null }))
    denied.current = false
    setView({ kind: 'loading' })
    setRefresh(previous => previous + 1)
  }

  function changeDate(field: 'fromDate' | 'toDate', value: string) {
    setDraft(previous => ({ ...previous, [field]: value, routeId: null }))
    setRouteQuery('')
    setSuggestions(null)
  }

  function select(tripId: string) {
    if (tripId === selectedTripId) { deselect(); return }
    if (view.kind !== 'ready' || !view.data.items.some(item => item.tripId === tripId)) return
    retainedSelection.current = null
    setOutsideStatusFilter(null)
    selectionRef.current = tripId
    selectionListed.current = true
    setSelectedTripId(tripId)
    onSelectTrip?.(tripId)
    const item = view.data.items.find(row => row.tripId === tripId)
    if (item) onPickTrip?.(item)
  }

  return <section className={`staff-departures${picker ? ' staff-departures-picker' : ''}`} aria-labelledby="staff-departures-title">
    <div className="staff-departures-heading">
      <div>{picker ? <h2 id="staff-departures-title">Chọn chuyến</h2> : <h1 id="staff-departures-title">Chuyến sắp khởi hành</h1>}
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
      <button ref={applyFiltersRef} type="submit">Áp dụng bộ lọc</button>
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
        <div className="staff-departures-summary"><p><strong>{tripCount}</strong> <span>Cập nhật lúc {departure(view.data.serverTime)} (giờ hệ thống)</span></p><button onClick={retry}>Làm mới</button></div>
        {selectedTrip && <div className="staff-departures-selection">
          <div role="status">
            <strong className="staff-departures-selection-label"><span aria-hidden="true">✓ </span>Đã chọn chuyến</strong>
            {/* The selected Trip's details are shown in the single listed row below; keep them here for screen readers only. */}
            <span className="sr-only">{selectedTrip.tripCode ?? 'Chưa có mã chuyến'} · {selectedTrip.route.routeName} · {departure(selectedTrip.firstStopDepartureTime)} (giờ Việt Nam) · {selectedTrip.vehicle.licensePlate} · {statusLabels[selectedTrip.status]}</span>
            {outsideStatusFilter?.tripId === selectedTrip.tripId && <p>Chuyến đang thao tác đã chuyển sang trạng thái ngoài bộ lọc.</p>}
          </div>
          <div className="staff-departures-selection-actions">
            {onOpenCheckIn && <button type="button" onClick={() => onOpenCheckIn(selectedTrip)}>Soát vé chuyến này</button>}
            {onOpenTripStatus && <button type="button" onClick={() => onOpenTripStatus(selectedTrip.tripId, selectedTrip)}>Cập nhật trạng thái</button>}
            <button type="button" className="staff-departures-clear" onClick={deselect}>Bỏ chọn chuyến</button>
          </div>
        </div>}
        {listedItems.length === 0 ? <div className="staff-departures-state"><h2>Không có chuyến phù hợp</h2><p>Hãy đổi bộ lọc hoặc làm mới danh sách.</p><button onClick={retry}>Thử lại</button></div>
          : <div className="staff-departures-list" ref={listRef}>
            <div className="staff-departures-columns" aria-hidden="true">
              <span>Giờ khởi hành</span><span>Mã chuyến</span><span>Tuyến</span><span>Xe được phân công</span><span>Trạng thái</span><span>Chọn chuyến</span>
            </div>
            {listedItems.map(item => <article className="staff-departures-trip" data-selected={item.tripId === selectedTripId} data-trip-id={item.tripId} key={item.tripId}>
              <div className="staff-departures-trip-time">
                <span className="staff-departures-field-label">Khởi hành tại điểm đầu</span>
                <time dateTime={item.firstStopDepartureTime}><strong>{departureTime.format(new Date(item.firstStopDepartureTime))}</strong><span>{departureDate.format(new Date(item.firstStopDepartureTime))}</span></time>
              </div>
              <div className="staff-departures-trip-code"><span className="staff-departures-field-label">Mã chuyến</span><strong>{item.tripCode ?? 'Chưa có mã chuyến'}</strong></div>
              <div className="staff-departures-trip-route"><span className="staff-departures-field-label">Tuyến</span><h2>{item.route.routeName}</h2><span>{item.route.routeCode}</span></div>
              <div className="staff-departures-trip-vehicle"><span className="staff-departures-field-label">Xe được phân công</span><strong>{item.vehicle.licensePlate}</strong><span>{item.vehicle.vehicleCode}</span></div>
              <div className="staff-departures-trip-status"><span className="staff-departures-field-label">Trạng thái chuyến</span><span className="staff-departures-status" data-status={item.status}>{statusLabels[item.status]}</span></div>
              <button className="staff-departures-select" aria-pressed={item.tripId === selectedTripId}
                title={item.tripId === selectedTripId ? 'Bấm để bỏ chọn và xem lại toàn bộ danh sách' : undefined} onClick={() => select(item.tripId)}>{item.tripId === selectedTripId ? '✓ Đã chọn' : 'Chọn chuyến'}</button>
              <dl className="staff-departures-facts">
                <div><dt>Vé đã phát hành</dt><dd>{count(item.ticketStatisticsAvailable, item.confirmedIssuedTicketCount)}</dd></div>
                <div><dt>Vé đã check-in</dt><dd>{count(item.ticketStatisticsAvailable, item.checkedInTicketCount)}</dd></div>
              </dl>

            </article>)}
          </div>}
      </>}
    </div>
  </section>
}
