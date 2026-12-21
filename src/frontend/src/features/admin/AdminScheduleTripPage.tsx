import { useEffect, useRef, useState } from 'react'
import { apiRequest } from '../../shared/api/httpClient'
import { AdminRouteStopPage } from './AdminRouteStopPage'
import './admin.css'

type Route = { id: string; code: string; name: string; active: boolean; stops: { id: string; name: string; order: number }[] }
type Vehicle = { vehicleId: string; vehicleCode: string; isActive: boolean }
type Schedule = { scheduleId: string; routeId: string; startDate: string | null; endDate: string | null;
  operatingDays: string[]; firstDepartureTime: string; retired: boolean }
type StopTiming = { stopId: string; arrivalOffsetMinutes: number | null; departureOffsetMinutes: number | null }
type LegFare = { fromStopId: string; toStopId: string; amountVnd: number | null }
type Trip = { tripId: string; tripCode: string; scheduleId: string; routeId: string; vehicleId: string;
  departureDate: string; status: string; stops: { stopId: string; arrival: string | null; departure: string | null }[]; fares: LegFare[] }
type ScheduleInput = { routeId: string; startDate: string; endDate: string; operatingDays: string[]; firstDepartureTime: string }
type GenerationInput = { scheduleId: string; vehicleId: string; startDate: string; endDate: string;
  stops: StopTiming[]; fares: LegFare[] }
type Preview = { departureDates: string[]; scheduleId: string; vehicleId: string;
  sampleStops: { stopId: string; arrival: string | null; departure: string | null }[]; fares: LegFare[] }
type EditConfiguration = { vehicleId: string; stops: StopTiming[]; fares: LegFare[] }

const weekdays = ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY']
const weekdayLabels: Record<string, string> = {
  MONDAY: 'Thứ 2',
  TUESDAY: 'Thứ 3',
  WEDNESDAY: 'Thứ 4',
  THURSDAY: 'Thứ 5',
  FRIDAY: 'Thứ 6',
  SATURDAY: 'Thứ 7',
  SUNDAY: 'Chủ nhật',
}
const tripStatusLabels: Record<string, string> = {
  Scheduled: 'Đã lên lịch',
  InProgress: 'Đang chạy',
  Departed: 'Đã khởi hành',
  InTransit: 'Đang chạy',
  Completed: 'Hoàn thành',
  Arrived: 'Đã đến nơi',
  Cancelled: 'Đã hủy',
  Delayed: 'Trễ giờ',
}
const emptySchedule: ScheduleInput = { routeId: '', startDate: '', endDate: '', operatingDays: [], firstDepartureTime: '08:00' }
const emptyGeneration: GenerationInput = { scheduleId: '', vehicleId: '', startDate: '', endDate: '', stops: [], fares: [] }
const emptyEdit: EditConfiguration = { vehicleId: '', stops: [], fares: [] }

function orderedStopIds(route?: Route): string[] {
  return [...(route?.stops ?? [])].sort((a, b) => a.order - b.order).map(stop => stop.id)
}

function sameStopOrder(stops: StopTiming[], route?: Route): boolean {
  const next = orderedStopIds(route)
  return stops.length === next.length && stops.every((stop, index) => stop.stopId === next[index])
}

function blankConfiguration(route?: Route): Pick<GenerationInput, 'stops' | 'fares'> {
  const ordered = [...(route?.stops ?? [])].sort((a, b) => a.order - b.order)
  return {
    stops: ordered.map((stop, index) => ({ stopId: stop.id, arrivalOffsetMinutes: null,
      departureOffsetMinutes: index === 0 ? 0 : null })),
    fares: ordered.slice(1).map((stop, index) => ({ fromStopId: ordered[index].id,
      toStopId: stop.id, amountVnd: null })),
  }
}

function completeConfiguration(stops: StopTiming[], fares: LegFare[]): boolean {
  if (stops.length < 2 || fares.length !== stops.length - 1 || stops[0].departureOffsetMinutes !== 0) return false
  let previous = -1
  for (let index = 0; index < stops.length; index++) {
    const stop = stops[index]
    if (!stop.stopId || (index > 0 && stop.arrivalOffsetMinutes === null)
      || (index < stops.length - 1 && stop.departureOffsetMinutes === null)) return false
    if (stop.arrivalOffsetMinutes !== null) {
      if (!Number.isSafeInteger(stop.arrivalOffsetMinutes) || stop.arrivalOffsetMinutes < 0
        || (index > 0 && stop.arrivalOffsetMinutes <= previous)
        || (index === 0 && stop.arrivalOffsetMinutes < previous)) return false
      previous = stop.arrivalOffsetMinutes
    }
    if (stop.departureOffsetMinutes !== null) {
      if (!Number.isSafeInteger(stop.departureOffsetMinutes) || stop.departureOffsetMinutes < 0
        || stop.departureOffsetMinutes < previous) return false
      previous = stop.departureOffsetMinutes
    }
    if (index < fares.length) {
      const fare = fares[index]
      if (fare.fromStopId !== stop.stopId || fare.toStopId !== stops[index + 1].stopId
        || fare.amountVnd === null || !Number.isSafeInteger(fare.amountVnd) || fare.amountVnd < 0) return false
    }
  }
  return true
}

function validWindow(start: string, end: string, schedule?: Schedule): boolean {
  if (!schedule?.startDate || !schedule.endDate || !start || !end
    || start < schedule.startDate || end > schedule.endDate || end < start) return false
  const days = (Date.parse(`${end}T00:00:00Z`) - Date.parse(`${start}T00:00:00Z`)) / 86400000 + 1
  return Number.isInteger(days) && days >= 1 && days <= 30
}

function firstDeparture(trip: Trip): Date | null {
  const raw = trip.stops[0]?.departure
  return raw ? new Date(raw) : null
}

function offsetMinutes(base: Date | null, raw: string | null): number | null {
  if (!base || !raw) return null
  return Math.round((new Date(raw).getTime() - base.getTime()) / 60000)
}

function localDateTime(raw: string | null): string {
  return raw ? new Date(raw).toLocaleString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh',
    dateStyle: 'short', timeStyle: 'short' }) : '—'
}

export function AdminScheduleTripPage({ onOpenRoutes }: { onOpenRoutes?: () => void } = {}) {
  const [routes, setRoutes] = useState<Route[]>([])
  const [vehicles, setVehicles] = useState<Vehicle[]>([])
  const [schedules, setSchedules] = useState<Schedule[]>([])
  const [trips, setTrips] = useState<Trip[]>([])
  const [scheduleId, setScheduleId] = useState<string | null>(null)
  const [tripId, setTripId] = useState<string | null>(null)
  const [scheduleForm, setScheduleForm] = useState<ScheduleInput>(emptySchedule)
  const [generation, setGeneration] = useState<GenerationInput>(emptyGeneration)
  const [edit, setEdit] = useState<EditConfiguration>(emptyEdit)
  const [preview, setPreview] = useState<{ input: GenerationInput; result: Preview } | null>(null)
  const previewRevision = useRef(0)
  const [message, setMessage] = useState('')
  const [formFeedback, setFormFeedback] = useState<{
    section: 'schedule' | 'trip'; text: string; failed: boolean
  } | null>(null)
  const [kpiState, setKpiState] = useState<'loading' | 'ready' | 'error'>('loading')
  const [busy, setBusy] = useState(false)
  const [showRouteStop, setShowRouteStop] = useState(false)
  const [editDepartureTime, setEditDepartureTime] = useState('08:00')
  const [editRouteId, setEditRouteId] = useState('')

  function invalidatePreview() { previewRevision.current++; setPreview(null) }

  async function reload() {
    invalidatePreview()
    const [nextRoutes, nextVehicles, nextSchedules, nextTrips] = await Promise.all([
      apiRequest<Route[]>('/admin/routes'), apiRequest<Vehicle[]>('/admin/vehicles'),
      apiRequest<Schedule[]>('/admin/schedules'), apiRequest<Trip[]>('/admin/trips'),
    ]).catch(error => {
      setKpiState('error')
      throw error
    })
    setKpiState('ready')
    setRoutes(nextRoutes); setVehicles(nextVehicles); setSchedules(nextSchedules); setTrips(nextTrips)
    setGeneration(current => {
      if (!current.scheduleId) return current
      const nextSchedule = nextSchedules.find(item => item.scheduleId === current.scheduleId)
      if (!nextSchedule || nextSchedule.retired) return emptyGeneration
      const nextRoute = nextRoutes.find(item => item.id === nextSchedule.routeId)
      if (!nextRoute) return { ...current, stops: [], fares: [] }
      if (sameStopOrder(current.stops, nextRoute)) return current
      return { ...current, ...blankConfiguration(nextRoute) }
    })
  }

  useEffect(() => {
    void Promise.all([apiRequest<Route[]>('/admin/routes'), apiRequest<Vehicle[]>('/admin/vehicles'),
      apiRequest<Schedule[]>('/admin/schedules'), apiRequest<Trip[]>('/admin/trips')])
      .then(([nextRoutes, nextVehicles, nextSchedules, nextTrips]) => {
        setRoutes(nextRoutes); setVehicles(nextVehicles); setSchedules(nextSchedules); setTrips(nextTrips); setKpiState('ready')
      }).catch(error => {
        setKpiState('error')
        setMessage((error as Error).message)
      })
  }, [])

  async function run(action: () => Promise<unknown>, success: string, section?: 'schedule' | 'trip') {
    setBusy(true); setMessage(''); setFormFeedback(null)
    let saved = false
    try {
      await action()
      saved = true
      await reload()
      if (section) setFormFeedback({ section, text: success, failed: false })
      else setMessage(success)
    } catch (error) {
      const text = saved ? `${success} Chưa tải lại được danh sách.` : (error as Error).message
      if (section) setFormFeedback({ section, text, failed: true })
      else setMessage(text)
    } finally { setBusy(false) }
  }

  function selectSchedule(schedule: Schedule) {
    setTripId(null)
    setScheduleId(schedule.scheduleId)
    setScheduleForm({ routeId: schedule.routeId, startDate: schedule.startDate ?? '',
      endDate: schedule.endDate ?? '', operatingDays: schedule.operatingDays,
      firstDepartureTime: schedule.firstDepartureTime })
    setGenerationSchedule(schedule.scheduleId)
  }

  function setGenerationSchedule(id: string) {
    setTripId(null)
    const schedule = schedules.find(item => item.scheduleId === id)
    const route = routes.find(item => item.id === schedule?.routeId)
    setGeneration({ ...emptyGeneration, scheduleId: id,
      startDate: schedule?.startDate ?? '', endDate: schedule?.startDate ?? '',
      ...blankConfiguration(route) })
    invalidatePreview()
  }

  function selectTrip(trip: Trip) {
    setTripId(trip.tripId)
    setEditRouteId(trip.routeId)
    const base = firstDeparture(trip)
    if (base) setEditDepartureTime(base.toLocaleTimeString('en-GB', { timeZone: 'Asia/Ho_Chi_Minh',
      hour: '2-digit', minute: '2-digit', hourCycle: 'h23' }))
    setEdit({ vehicleId: trip.vehicleId,
      stops: trip.stops.map(stop => ({ stopId: stop.stopId,
        arrivalOffsetMinutes: offsetMinutes(base, stop.arrival),
        departureOffsetMinutes: offsetMinutes(base, stop.departure) })), fares: trip.fares })
    invalidatePreview()
  }

  function updateStop(index: number, key: 'arrivalOffsetMinutes' | 'departureOffsetMinutes', raw: string) {
    const value = raw === '' ? null : Number(raw)
    if (tripId) setEdit(current => ({ ...current, stops: current.stops.map((stop, position) =>
      position === index
        ? { ...stop, [key]: value, departureOffsetMinutes: position === current.stops.length - 1
          ? null : key === 'departureOffsetMinutes' ? value : stop.departureOffsetMinutes }
        : stop) }))
    else setGeneration(current => ({ ...current, stops: current.stops.map((stop, position) =>
      position === index ? { ...stop, [key]: value } : stop) }))
    invalidatePreview()
  }

  function updateFare(index: number, raw: string) {
    const amountVnd = raw === '' ? null : Number(raw)
    if (tripId) setEdit(current => ({ ...current, fares: current.fares.map((fare, position) =>
      position === index ? { ...fare, amountVnd } : fare) }))
    else setGeneration(current => ({ ...current, fares: current.fares.map((fare, position) =>
      position === index ? { ...fare, amountVnd } : fare) }))
    invalidatePreview()
  }

  async function previewGeneration() {
    const input = structuredClone(generation)
    const revision = ++previewRevision.current
    setPreview(null); setBusy(true); setMessage(''); setFormFeedback(null)
    try {
      const result = await apiRequest<Preview>('/admin/trip-generations/preview', { method: 'POST', body: input })
      if (revision === previewRevision.current) {
        setPreview({ input, result }); setMessage('Đã kiểm tra bản xem trước.')
      }
    } catch (error) {
      if (revision === previewRevision.current) setMessage((error as Error).message)
    } finally { setBusy(false) }
  }

  const selectedSchedule = schedules.find(item => item.scheduleId === generation.scheduleId)
  const selectedTrip = trips.find(item => item.tripId === tripId)
  const isScheduledTrip = selectedTrip?.status === 'Scheduled'
  const selectedRoute = routes.find(item => item.id === (tripId ? editRouteId : selectedSchedule?.routeId))
  const stopNames = new Map(selectedRoute?.stops.map(stop => [stop.id, stop.name]) ?? [])
  const active = tripId ? edit : generation
  const canPreview = !tripId && Boolean(generation.scheduleId && generation.vehicleId && selectedSchedule
    && !selectedSchedule.retired && validWindow(generation.startDate, generation.endDate, selectedSchedule)
    && completeConfiguration(generation.stops, generation.fares))
  const canEdit = Boolean(tripId && isScheduledTrip && editRouteId && edit.vehicleId && editDepartureTime
    && completeConfiguration(edit.stops, edit.fares))
  const canConfirm = !tripId && preview !== null
    && JSON.stringify(generation) === JSON.stringify(preview.input)

  const activeRouteCount = routes.filter(route => route.active).length
  const kpiPlaceholder = kpiState === 'loading' ? 'Đang tải…' : 'Chưa có dữ liệu'
  const activeVehicleCount = vehicles.filter(vehicle => vehicle.isActive).length
  const activeScheduleCount = schedules.filter(schedule => !schedule.retired).length

  if (showRouteStop) {
    return (
      <div>
        <div className="adm-subview-bar">
          <button
            type="button"
            className="adm-btn adm-btn-secondary"
            onClick={() => { setShowRouteStop(false); void reload() }}
          >
            Quay lại quản lý lịch và chuyến
          </button>
        </div>
        <AdminRouteStopPage />
      </div>
    )
  }

  return (
    <div className="admin-shell">
      <header className="adm-header">
        <div className="adm-header-copy">
          <h1>Quản lý lịch và chuyến</h1>
          <p className="adm-subtitle">
            Ngày chạy tính theo giờ Việt Nam. Xác nhận tạo chuyến sẽ kiểm tra lại dữ liệu hiện tại.
          </p>
        </div>
        <div className="adm-header-actions">
          <button
            type="button"
            className="adm-btn adm-btn-secondary"
            onClick={() => {
              if (onOpenRoutes) onOpenRoutes()
              else setShowRouteStop(true)
            }}
          >
            Quản lý tuyến và điểm dừng
          </button>
        </div>
      </header>

      <div className="adm-kpi-grid" aria-label="Tóm tắt vận hành">
        <div className="adm-kpi-card is-success">
          <span className="adm-kpi-label">Tuyến đang hoạt động</span>
          <strong className="adm-kpi-value">{kpiState === 'ready' ? activeRouteCount : kpiPlaceholder}</strong>
        </div>
        <div className="adm-kpi-card is-info">
          <span className="adm-kpi-label">Xe sẵn sàng</span>
          <strong className="adm-kpi-value">{kpiState === 'ready' ? activeVehicleCount : kpiPlaceholder}</strong>
        </div>
        <div className="adm-kpi-card is-accent">
          <span className="adm-kpi-label">Lịch đang chạy</span>
          <strong className="adm-kpi-value">{kpiState === 'ready' ? activeScheduleCount : kpiPlaceholder}</strong>
        </div>
        <div className="adm-kpi-card is-info">
          <span className="adm-kpi-label">Tổng số chuyến</span>
          <strong className="adm-kpi-value">{kpiState === 'ready' ? trips.length : kpiPlaceholder}</strong>
        </div>
      </div>

      {message && <p role="status" className="admin-message">{message}</p>}

      <div className="adm-split">
        <section className="adm-card" aria-labelledby="schedule-heading">
          <div className="adm-card-head">
            <div className="adm-card-title-group">
              <h2 id="schedule-heading">Lịch khởi hành</h2>
              <span className="adm-count-pill">{schedules.length}</span>
            </div>
            <button
              type="button"
              className="adm-btn adm-btn-secondary adm-btn-sm"
              onClick={() => { setScheduleId(null); setScheduleForm(emptySchedule) }}
            >
              Tạo lịch mới
            </button>
          </div>

          <div className="adm-card-body">
            {schedules.length > 0 ? (
              <ul className="adm-item-list">
                {schedules.map(schedule => {
                  const routeCode = routes.find(route => route.id === schedule.routeId)?.code ?? schedule.routeId
                  return (
                    <li key={schedule.scheduleId}>
                      <button
                        type="button"
                        className={`adm-item-btn ${scheduleId === schedule.scheduleId ? 'is-selected' : ''}`}
                        onClick={() => selectSchedule(schedule)}
                      >
                        <span className="adm-item-main">
                          <span className="adm-item-title">
                            {routeCode} · {schedule.firstDepartureTime}
                          </span>
                          {(schedule.startDate || schedule.endDate) && (
                            <span className="adm-item-sub">
                              {schedule.startDate ?? '—'} → {schedule.endDate ?? '—'}
                            </span>
                          )}
                        </span>
                        <span className={`adm-badge ${schedule.retired ? 'is-neutral' : 'is-active'}`}>
                          {schedule.retired ? 'Đã ngừng' : 'Hoạt động'}
                        </span>
                      </button>
                    </li>
                  )
                })}
              </ul>
            ) : (
              <p className="adm-empty">Chưa có lịch khởi hành nào. Điền biểu mẫu bên dưới để tạo mới.</p>
            )}

            <hr className="adm-divider" />

            <form
              className="adm-form"
              onSubmit={event => {
                event.preventDefault()
                void run(async () => {
                  await apiRequest<Schedule>(
                    scheduleId ? `/admin/schedules/${scheduleId}` : '/admin/schedules',
                    { method: scheduleId ? 'PUT' : 'POST', body: scheduleForm },
                  )
                }, 'Lưu lịch thành công.', 'schedule')
              }}
            >
              <p className="adm-form-title">
                {scheduleId ? 'Cập nhật lịch đã chọn' : 'Thiết lập lịch khởi hành mới'}
              </p>
              <label className="adm-field">
                Tuyến
                <select
                  required
                  value={scheduleForm.routeId}
                  onChange={event => setScheduleForm({ ...scheduleForm, routeId: event.target.value })}
                >
                  <option value="">Chọn tuyến</option>
                  {routes
                    .filter(route => route.active || route.id === scheduleForm.routeId)
                    .map(route => (
                      <option key={route.id} value={route.id} disabled={!route.active}>
                        {route.code} · {route.name}{route.active ? '' : ' (Ngừng hoạt động)'}
                      </option>
                    ))}
                </select>
              </label>

              <div className="adm-form-row">
                <label className="adm-field">
                  Ngày bắt đầu
                  <input
                    type="date"
                    required
                    value={scheduleForm.startDate}
                    onChange={event => setScheduleForm({ ...scheduleForm, startDate: event.target.value })}
                  />
                </label>
                <label className="adm-field">
                  Ngày kết thúc
                  <input
                    type="date"
                    required
                    value={scheduleForm.endDate}
                    onChange={event => setScheduleForm({ ...scheduleForm, endDate: event.target.value })}
                  />
                </label>
              </div>

              <label className="adm-field">
                Giờ rời điểm đầu
                <input
                  type="time"
                  required
                  value={scheduleForm.firstDepartureTime}
                  onChange={event => setScheduleForm({ ...scheduleForm, firstDepartureTime: event.target.value })}
                />
              </label>

              <fieldset className="adm-weekdays">
                <legend>Thứ chạy</legend>
                <div className="adm-weekday-grid">
                  {weekdays.map(day => (
                    <label key={day} className="adm-weekday-chip">
                      <input
                        type="checkbox"
                        checked={scheduleForm.operatingDays.includes(day)}
                        onChange={event => setScheduleForm({
                          ...scheduleForm,
                          operatingDays: event.target.checked
                            ? [...scheduleForm.operatingDays, day]
                            : scheduleForm.operatingDays.filter(value => value !== day),
                        })}
                      />
                      <span>{weekdayLabels[day] ?? day}</span>
                    </label>
                  ))}
                </div>
              </fieldset>

              <div className="admin-actions">
                <button className="adm-btn adm-btn-primary" disabled={busy}>Lưu lịch</button>
                {scheduleId && (
                  <button
                    type="button"
                    className="adm-btn adm-btn-danger"
                    disabled={busy}
                    onClick={() => {
                      if (window.confirm('Ngừng tạo chuyến từ lịch này?')) {
                        void run(
                          () => apiRequest<Schedule>(`/admin/schedules/${scheduleId}/retire`, { method: 'PATCH' }),
                          'Đã ngừng lịch.',
                        )
                      }
                    }}
                  >
                    Ngừng lịch
                  </button>
                )}
              </div>
              {formFeedback?.section === 'schedule' && (
                <p role={formFeedback.failed ? 'alert' : 'status'} className={formFeedback.failed ? 'adm-alert' : 'admin-message'}>
                  {formFeedback.text}
                </p>
              )}
            </form>
          </div>
        </section>

        <section className="adm-card" aria-labelledby="generation-heading">
          <div className="adm-card-head">
            <div className="adm-card-title-group">
              <h2 id="generation-heading">{tripId ? 'Sửa chuyến' : 'Tạo chuyến'}</h2>
              <span className={`adm-badge ${tripId ? 'is-warning' : 'is-info'}`}>
                {tripId ? (selectedTrip?.tripCode ?? 'Đang chỉnh sửa') : 'Sinh theo lịch'}
              </span>
            </div>
            {tripId && (
              <button
                type="button"
                className="adm-btn adm-btn-secondary adm-btn-sm"
                onClick={() => { setTripId(null); invalidatePreview() }}
              >
                Chuyển về tạo chuyến
              </button>
            )}
          </div>

          <div className="adm-card-body">
            <div className="adm-form-row">
              <label className="adm-field">
                Lịch
                <select value={generation.scheduleId} onChange={event => setGenerationSchedule(event.target.value)}>
                  <option value="">Chọn lịch</option>
                  {schedules
                    .filter(schedule => !schedule.retired)
                    .map(schedule => {
                      const routeCode = routes.find(route => route.id === schedule.routeId)?.code ?? schedule.routeId
                      return (
                        <option key={schedule.scheduleId} value={schedule.scheduleId}>
                          {routeCode} · {schedule.firstDepartureTime} ({schedule.scheduleId.slice(0, 8)})
                        </option>
                      )
                    })}
                </select>
              </label>

              <label className="adm-field">
                Xe
                <select
                  value={active.vehicleId}
                  onChange={event => {
                    if (tripId) setEdit({ ...edit, vehicleId: event.target.value })
                    else setGeneration({ ...generation, vehicleId: event.target.value })
                    invalidatePreview()
                  }}
                >
                  <option value="">Chọn xe</option>
                  {vehicles
                    .filter(vehicle => vehicle.isActive || (Boolean(tripId) && vehicle.vehicleId === edit.vehicleId))
                    .map(vehicle => (
                      <option key={vehicle.vehicleId} value={vehicle.vehicleId} disabled={!vehicle.isActive}>
                        {vehicle.vehicleCode}{vehicle.isActive ? '' : ' (Ngừng hoạt động)'}
                      </option>
                    ))}
                </select>
              </label>
            </div>

            {!tripId && (
              <div className="adm-form-row">
                <label className="adm-field">
                  Từ ngày
                  <input
                    type="date"
                    value={generation.startDate}
                    onChange={event => { setGeneration({ ...generation, startDate: event.target.value }); invalidatePreview() }}
                  />
                </label>
                <label className="adm-field">
                  Đến ngày
                  <input
                    type="date"
                    value={generation.endDate}
                    onChange={event => { setGeneration({ ...generation, endDate: event.target.value }); invalidatePreview() }}
                  />
                </label>
              </div>
            )}

            {tripId && (
              <div className="adm-form-row">
                <label className="adm-field">
                  Giờ đi đầu tiên khi sửa chuyến
                  <input
                    type="time"
                    value={editDepartureTime}
                    onChange={event => { setEditDepartureTime(event.target.value); invalidatePreview() }}
                  />
                </label>
                <label className="adm-field">
                  Tuyến khi sửa chuyến
                  <select
                    value={editRouteId}
                    onChange={event => {
                      const route = routes.find(item => item.id === event.target.value)
                      setEditRouteId(event.target.value)
                      setEdit(current => ({ ...current, ...blankConfiguration(route) }))
                      invalidatePreview()
                    }}
                  >
                    <option value="">Chọn tuyến</option>
                    {routes
                      .filter(route => route.active || route.id === editRouteId)
                      .map(route => (
                        <option key={route.id} value={route.id} disabled={!route.active}>
                          {route.code} · {route.name}{route.active ? '' : ' (Ngừng hoạt động)'}
                        </option>
                      ))}
                  </select>
                </label>
              </div>
            )}

            <hr className="adm-divider" />

            <p className="adm-hint">Nhập số phút tính từ giờ khởi hành. Điểm đầu rời bến ở phút 0.</p>

            {active.stops.length > 0 ? (
              <div className="adm-stop-timeline">
                {active.stops.map((stop, index) => (
                  <div key={stop.stopId} className="adm-stop-step">
                    <div className="adm-stop-step-head">
                      <span className="adm-step-num" aria-hidden="true">{index + 1}</span>
                      <strong>{stopNames.get(stop.stopId) ?? stop.stopId}</strong>
                    </div>
                    <div className="adm-stop-fields">
                      {index > 0 && (
                        <label className="adm-field">
                          Cập bến (phút)
                          <input
                            type="number"
                            min="0"
                            value={stop.arrivalOffsetMinutes ?? ''}
                            onChange={event => updateStop(index, 'arrivalOffsetMinutes', event.target.value)}
                          />
                        </label>
                      )}
                      {index < active.stops.length - 1 && (
                        <label className="adm-field">
                          Rời bến (phút)
                          <input
                            type="number"
                            min="0"
                            readOnly={index === 0}
                            value={stop.departureOffsetMinutes ?? ''}
                            onChange={event => updateStop(index, 'departureOffsetMinutes', event.target.value)}
                          />
                        </label>
                      )}
                      {index < active.fares.length && (
                        <label className="adm-field">
                          Giá chặng tới (VND)
                          <input
                            type="number"
                            min="0"
                            step="1"
                            value={active.fares[index].amountVnd ?? ''}
                            onChange={event => updateFare(index, event.target.value)}
                          />
                        </label>
                      )}
                    </div>
                  </div>
                ))}
              </div>
            ) : (
              <p className="adm-empty">
                {tripId
                  ? 'Chọn tuyến để cấu hình thời gian điểm dừng và giá chặng.'
                  : 'Chọn một lịch khởi hành bên trái hoặc ở mục Lịch phía trên để cấu hình giờ dừng và giá vé.'}
              </p>
            )}

            {!tripId && !canPreview && (
              <p className="adm-notice-lock">
                Điền các ô giờ cập bến, rời bến và giá chặng đang hiển thị trước khi xem trước. Giá 0 cần được nhập rõ.
              </p>
            )}

            <div className="admin-actions">
              {!tripId && (
                <button
                  type="button"
                  className="adm-btn adm-btn-secondary"
                  disabled={busy || !canPreview}
                  onClick={() => void previewGeneration()}
                >
                  Xem trước
                </button>
              )}
              {!tripId && (
                <button
                  type="button"
                  className="adm-btn adm-btn-volt"
                  disabled={busy || !canConfirm}
                  onClick={() => {
                    if (preview) {
                      void run(
                        () => apiRequest<Trip[]>('/admin/trip-generations', { method: 'POST', body: preview.input }),
                        'Tạo chuyến thành công.',
                        'trip',
                      )
                    }
                  }}
                >
                  Xác nhận tạo
                </button>
              )}
              {tripId && (
                <button
                  type="button"
                  className="adm-btn adm-btn-primary"
                  disabled={busy || !canEdit}
                  onClick={() => void run(
                    () => apiRequest<Trip>(`/admin/trips/${tripId}`, {
                      method: 'PUT',
                      body: {
                        routeId: editRouteId,
                        vehicleId: edit.vehicleId,
                        firstDepartureTime: editDepartureTime,
                        stops: edit.stops,
                        fares: edit.fares,
                      },
                    }),
                    'Đã cập nhật chuyến.',
                  )}
                >
                  Lưu sửa chuyến
                </button>
              )}
            </div>

            {formFeedback?.section === 'trip' && (
              <p role={formFeedback.failed ? 'alert' : 'status'} className={formFeedback.failed ? 'adm-alert' : 'admin-message'}>
                {formFeedback.text}
              </p>
            )}
            {!tripId && preview && (
              <div className="adm-preview-box" aria-label="Chi tiết xem trước">
                <p>
                  <strong>Xem trước {preview.result.departureDates.length} chuyến:</strong>{' '}
                  {preview.result.departureDates.join(', ')}
                </p>
                <p>
                  Xe: {vehicles.find(vehicle => vehicle.vehicleId === preview.result.vehicleId)?.vehicleCode ?? preview.result.vehicleId}
                </p>
                <div className="adm-preview-lists">
                  <ul>
                    {preview.result.sampleStops.map((stop, index, stops) => (
                      <li key={stop.stopId}>
                        {stopNames.get(stop.stopId) ?? stop.stopId}
                        {index > 0 && ` · Cập bến ${localDateTime(stop.arrival)}`}
                        {index < stops.length - 1 && ` · Rời bến ${localDateTime(stop.departure)}`}
                      </li>
                    ))}
                  </ul>
                  <ul>
                    {preview.result.fares.map(fare => (
                      <li key={`${fare.fromStopId}-${fare.toStopId}`}>
                        {stopNames.get(fare.fromStopId) ?? fare.fromStopId} → {stopNames.get(fare.toStopId) ?? fare.toStopId}: {fare.amountVnd} VND
                      </li>
                    ))}
                  </ul>
                </div>
              </div>
            )}
          </div>
        </section>
      </div>

      <section className="adm-card" aria-labelledby="trip-heading">
        <div className="adm-card-head">
          <div className="adm-card-title-group">
            <h2 id="trip-heading">Chuyến đã lưu</h2>
            <span className="adm-count-pill">{trips.length}</span>
          </div>
          {tripId && (
            <button
              type="button"
              className="adm-btn adm-btn-danger adm-btn-sm"
              disabled={busy || !isScheduledTrip}
              onClick={() => {
                if (window.confirm('Xóa chuyến chưa được sử dụng?')) {
                  void run(async () => {
                    await apiRequest<void>(`/admin/trips/${tripId}`, { method: 'DELETE', expectEmpty: true })
                    setTripId(null)
                  }, 'Đã xóa chuyến.')
                }
              }}
            >
              Xóa chuyến chưa dùng
            </button>
          )}
        </div>

        <div className="adm-card-body">
          {trips.length > 0 ? (
            <ul className="adm-trips-grid">
              {trips.map(trip => {
                const badgeClass = trip.status === 'Scheduled'
                  ? 'is-active'
                  : trip.status === 'Cancelled'
                    ? 'is-danger'
                    : 'is-info'
                return (
                  <li key={trip.tripId}>
                    <button
                      type="button"
                      className={`adm-item-btn ${tripId === trip.tripId ? 'is-selected' : ''}`}
                      onClick={() => selectTrip(trip)}
                    >
                      <span className="adm-item-main">
                        <span className="adm-item-title adm-mono">{trip.tripCode}</span>
                        <span className="adm-item-sub">{trip.departureDate}</span>
                      </span>
                      <span className={`adm-badge ${badgeClass}`}>{tripStatusLabels[trip.status] ?? trip.status}</span>
                    </button>
                  </li>
                )
              })}
            </ul>
          ) : (
            <p className="adm-empty">Chưa có chuyến xe nào được tạo.</p>
          )}
        </div>
      </section>
    </div>
  )
}
