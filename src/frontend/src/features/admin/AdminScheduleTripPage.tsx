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

export function AdminScheduleTripPage() {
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
    ])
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
        setRoutes(nextRoutes); setVehicles(nextVehicles); setSchedules(nextSchedules); setTrips(nextTrips)
      }).catch(error => setMessage((error as Error).message))
  }, [])

  async function run(action: () => Promise<unknown>, success: string) {
    setBusy(true); setMessage('')
    try { await action(); await reload(); setMessage(success) }
    catch (error) { setMessage((error as Error).message) }
    finally { setBusy(false) }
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
      position === index ? { ...stop, [key]: value } : stop) }))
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
    setPreview(null); setBusy(true); setMessage('')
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

  if (showRouteStop) return <div><button type="button" onClick={() => { setShowRouteStop(false); void reload() }}>Quay lại quản lý lịch và chuyến</button>
    <AdminRouteStopPage /></div>

  return <div className="admin-shell">
    <h1>Quản lý lịch và chuyến</h1>
    <button type="button" onClick={() => setShowRouteStop(true)}>Quản lý tuyến và điểm dừng</button>
    <p>Ngày chạy tính theo Asia/Ho_Chi_Minh. Xác nhận tạo chuyến sẽ kiểm tra lại dữ liệu hiện tại.</p>
    {message && <p role="status" className="admin-message">{message}</p>}
    <div className="admin-grid">
      <section aria-labelledby="schedule-heading">
        <h2 id="schedule-heading">Lịch khởi hành</h2>
        <ul>{schedules.map(schedule => <li key={schedule.scheduleId}>
          <button type="button" onClick={() => selectSchedule(schedule)}>
            {routes.find(route => route.id === schedule.routeId)?.code ?? schedule.routeId} · {schedule.firstDepartureTime} · {schedule.retired ? 'Đã ngừng' : 'Hoạt động'}
          </button></li>)}</ul>
        <button type="button" onClick={() => { setScheduleId(null); setScheduleForm(emptySchedule) }}>Tạo lịch mới</button>
        <form onSubmit={event => { event.preventDefault(); void run(async () => {
          await apiRequest<Schedule>(scheduleId ? `/admin/schedules/${scheduleId}` : '/admin/schedules',
            { method: scheduleId ? 'PUT' : 'POST', body: scheduleForm })
        }, 'Đã lưu lịch.') }}>
          <label>Tuyến<select required value={scheduleForm.routeId} onChange={event => setScheduleForm({ ...scheduleForm, routeId: event.target.value })}>
            <option value="">Chọn tuyến</option>{routes.filter(route => route.active || route.id === scheduleForm.routeId).map(route =>
              <option key={route.id} value={route.id} disabled={!route.active}>
                {route.code} · {route.name}{route.active ? '' : ' (Ngừng hoạt động)'}
              </option>)}
          </select></label>
          <label>Ngày bắt đầu<input type="date" required value={scheduleForm.startDate} onChange={event => setScheduleForm({ ...scheduleForm, startDate: event.target.value })}/></label>
          <label>Ngày kết thúc<input type="date" required value={scheduleForm.endDate} onChange={event => setScheduleForm({ ...scheduleForm, endDate: event.target.value })}/></label>
          <label>Giờ rời điểm đầu<input type="time" required value={scheduleForm.firstDepartureTime} onChange={event => setScheduleForm({ ...scheduleForm, firstDepartureTime: event.target.value })}/></label>
          <fieldset><legend>Thứ chạy</legend>{weekdays.map(day => <label key={day}><input type="checkbox" checked={scheduleForm.operatingDays.includes(day)} onChange={event => setScheduleForm({ ...scheduleForm,
            operatingDays: event.target.checked ? [...scheduleForm.operatingDays, day] : scheduleForm.operatingDays.filter(value => value !== day) })}/> {day}</label>)}</fieldset>
          <div className="admin-actions"><button disabled={busy}>Lưu lịch</button>
            {scheduleId && <button type="button" disabled={busy} onClick={() => { if (window.confirm('Ngừng tạo chuyến từ lịch này?')) void run(() => apiRequest<Schedule>(`/admin/schedules/${scheduleId}/retire`, { method: 'PATCH' }), 'Đã ngừng lịch.') }}>Ngừng lịch</button>}</div>
        </form>
      </section>
      <section aria-labelledby="generation-heading">
        <h2 id="generation-heading">{tripId ? 'Sửa chuyến' : 'Tạo chuyến'}</h2>
        <label>Lịch<select value={generation.scheduleId} onChange={event => setGenerationSchedule(event.target.value)}>
          <option value="">Chọn lịch</option>{schedules.filter(schedule => !schedule.retired).map(schedule => <option key={schedule.scheduleId} value={schedule.scheduleId}>{schedule.scheduleId}</option>)}
        </select></label>
        <label>Xe<select value={active.vehicleId} onChange={event => {
          if (tripId) setEdit({ ...edit, vehicleId: event.target.value })
          else setGeneration({ ...generation, vehicleId: event.target.value })
          invalidatePreview()
        }}>
          <option value="">Chọn xe</option>{vehicles.filter(vehicle => vehicle.isActive || (Boolean(tripId) && vehicle.vehicleId === edit.vehicleId)).map(vehicle =>
            <option key={vehicle.vehicleId} value={vehicle.vehicleId} disabled={!vehicle.isActive}>
              {vehicle.vehicleCode}{vehicle.isActive ? '' : ' (Ngừng hoạt động)'}
            </option>)}
        </select></label>
        {!tripId && <label>Từ ngày<input type="date" value={generation.startDate} onChange={event => { setGeneration({ ...generation, startDate: event.target.value }); invalidatePreview() }}/></label>}
        {!tripId && <label>Đến ngày<input type="date" value={generation.endDate} onChange={event => { setGeneration({ ...generation, endDate: event.target.value }); invalidatePreview() }}/></label>}
        {tripId && <label>Giờ đi đầu tiên khi sửa chuyến<input type="time" value={editDepartureTime}
          onChange={event => { setEditDepartureTime(event.target.value); invalidatePreview() }}/></label>}
        {tripId && <label>Tuyến khi sửa chuyến<select value={editRouteId} onChange={event => {
          const route = routes.find(item => item.id === event.target.value)
          setEditRouteId(event.target.value)
          setEdit(current => ({ ...current, ...blankConfiguration(route) }))
          invalidatePreview()
        }}><option value="">Chọn tuyến</option>{routes.filter(route => route.active || route.id === editRouteId).map(route =>
          <option key={route.id} value={route.id} disabled={!route.active}>
            {route.code} · {route.name}{route.active ? '' : ' (Ngừng hoạt động)'}
          </option>)}</select></label>}
        <p>Giờ tại điểm dừng tính bằng phút từ giờ khởi hành đầu tiên.</p>
        {active.stops.map((stop, index) => <div key={stop.stopId}>
          <strong>{stopNames.get(stop.stopId) ?? stop.stopId}</strong>
          <label>Đến<input type="number" min="0" value={stop.arrivalOffsetMinutes ?? ''} onChange={event => updateStop(index, 'arrivalOffsetMinutes', event.target.value)}/></label>
          <label>Đi<input type="number" min="0" value={stop.departureOffsetMinutes ?? ''} onChange={event => updateStop(index, 'departureOffsetMinutes', event.target.value)}/></label>
          {index < active.fares.length && <label>Giá chặng tới (VND)<input type="number" min="0" step="1" value={active.fares[index].amountVnd ?? ''}
            onChange={event => updateFare(index, event.target.value)}/></label>}
        </div>)}
        <div className="admin-actions">
          {!tripId && <button type="button" disabled={busy || !canPreview} onClick={() => void previewGeneration()}>Xem trước</button>}
          {!tripId && <button type="button" disabled={busy || !canConfirm} onClick={() => {
            if (preview) void run(() => apiRequest<Trip[]>('/admin/trip-generations',
              { method: 'POST', body: preview.input }), 'Đã tạo chuyến.')
          }}>Xác nhận tạo</button>}
          {tripId && <button type="button" disabled={busy || !canEdit} onClick={() => void run(() => apiRequest<Trip>(`/admin/trips/${tripId}`,
            { method: 'PUT', body: { routeId: editRouteId, vehicleId: edit.vehicleId,
              firstDepartureTime: editDepartureTime,
              stops: edit.stops, fares: edit.fares } }), 'Đã cập nhật chuyến.')}>Lưu sửa chuyến</button>}
        </div>
        {!tripId && !canPreview && <p>Điền đủ giờ đến, giờ đi và giá từng chặng trước khi xem trước. Giá 0 cần được nhập rõ.</p>}
        {!tripId && preview && <div aria-label="Chi tiết xem trước">
          <p>Xem trước {preview.result.departureDates.length} chuyến: {preview.result.departureDates.join(', ')}</p>
          <p>Xe: {vehicles.find(vehicle => vehicle.vehicleId === preview.result.vehicleId)?.vehicleCode ?? preview.result.vehicleId}</p>
          <ul>{preview.result.sampleStops.map(stop => <li key={stop.stopId}>
            {stopNames.get(stop.stopId) ?? stop.stopId}: đến {localDateTime(stop.arrival)}, đi {localDateTime(stop.departure)}
          </li>)}</ul>
          <ul>{preview.result.fares.map(fare => <li key={`${fare.fromStopId}-${fare.toStopId}`}>
            {stopNames.get(fare.fromStopId) ?? fare.fromStopId} → {stopNames.get(fare.toStopId) ?? fare.toStopId}: {fare.amountVnd} VND
          </li>)}</ul>
        </div>}
      </section>
      <section aria-labelledby="trip-heading">
        <h2 id="trip-heading">Chuyến đã lưu</h2>
        <ul>{trips.map(trip => <li key={trip.tripId}><button type="button" onClick={() => selectTrip(trip)}>
          {trip.tripCode} · {trip.departureDate} · {trip.status}
        </button></li>)}</ul>
        {tripId && <button type="button" disabled={busy || !isScheduledTrip} onClick={() => { if (window.confirm('Xóa chuyến chưa được sử dụng?')) void run(async () => {
          await apiRequest<void>(`/admin/trips/${tripId}`, { method: 'DELETE', expectEmpty: true }); setTripId(null)
        }, 'Đã xóa chuyến.') }}>Xóa chuyến chưa dùng</button>}
      </section>
    </div>
  </div>
}
