import { useEffect, useState } from 'react'
import { adminApi, type Route, type RouteInput, type Stop, type StopInput } from './adminApi'
import './admin.css'

const emptyStop: StopInput = { name: '', address: '', active: true }
const emptyRoute: RouteInput = { code: '', name: '', stopIds: [], active: true }

export function AdminRouteStopPage() {
  const [stops, setStops] = useState<Stop[]>([])
  const [routes, setRoutes] = useState<Route[]>([])
  const [stopId, setStopId] = useState<string | null>(null)
  const [routeId, setRouteId] = useState<string | null>(null)
  const [stopForm, setStopForm] = useState<StopInput>(emptyStop)
  const [routeForm, setRouteForm] = useState<RouteInput>(emptyRoute)
  const [message, setMessage] = useState('')
  const [busy, setBusy] = useState(false)

  async function reload() {
    const [nextStops, nextRoutes] = await Promise.all([adminApi.stops(), adminApi.routes()])
    setStops(nextStops); setRoutes(nextRoutes)
  }
  useEffect(() => {
    void Promise.all([adminApi.stops(), adminApi.routes()])
      .then(([nextStops, nextRoutes]) => { setStops(nextStops); setRoutes(nextRoutes) })
      .catch(error => setMessage((error as Error).message))
  }, [])

  async function run(action: () => Promise<unknown>, success: string) {
    setBusy(true); setMessage('')
    try { await action(); await reload(); setMessage(success) }
    catch (error) { setMessage((error as Error).message) }
    finally { setBusy(false) }
  }

  function selectStop(stop: Stop) {
    setStopId(stop.id)
    setStopForm({ name: stop.name, address: stop.address, active: stop.active })
  }
  function selectRoute(route: Route) {
    setRouteId(route.id)
    setRouteForm({ code: route.code, name: route.name, active: route.active, stopIds: route.stops.map(stop => stop.id) })
  }
  function moveStop(index: number, offset: number) {
    const next = [...routeForm.stopIds]
    const target = index + offset
    if (target < 0 || target >= next.length) return
    ;[next[index], next[target]] = [next[target], next[index]]
    setRouteForm({ ...routeForm, stopIds: next })
  }
  const selectedRoute = routes.find(route => route.id === routeId)
  const selectedStop = stops.find(stop => stop.id === stopId)

  return <div className="admin-shell">
    <header><a href="/">BusTrip</a><h1>Quản lý tuyến và điểm dừng</h1><p>Chỉ dành cho Quản trị viên</p></header>
    <main>
      {message && <p role="status" className="admin-message">{message}</p>}
      <div className="admin-grid">
        <section aria-labelledby="stops-heading">
          <h2 id="stops-heading">Điểm dừng</h2>
          <ul>{stops.map(stop => <li key={stop.id}><button type="button" onClick={() => selectStop(stop)}>{stop.name} · {stop.active ? 'Đang dùng' : 'Ngừng dùng'}</button></li>)}</ul>
          <button type="button" onClick={() => { setStopId(null); setStopForm(emptyStop) }}>Thêm điểm dừng</button>
          <form onSubmit={event => { event.preventDefault(); void run(() => adminApi.saveStop(stopId, stopForm), 'Đã lưu điểm dừng.') }}>
            <h3>{stopId ? 'Sửa điểm dừng' : 'Tạo điểm dừng'}</h3>
            <label>Tên<input required value={stopForm.name} disabled={!!selectedStop?.everUsed} onChange={event => setStopForm({ ...stopForm, name: event.target.value })}/></label>
            <label>Địa chỉ<input required value={stopForm.address} disabled={!!selectedStop?.everUsed} onChange={event => setStopForm({ ...stopForm, address: event.target.value })}/></label>
            <label><input type="checkbox" checked={stopForm.active} onChange={event => setStopForm({ ...stopForm, active: event.target.checked })}/> Đang hoạt động</label>
            {selectedStop?.everUsed && <p>Tên và địa chỉ đã được dùng trong tuyến, chỉ có thể đổi trạng thái hoạt động.</p>}
            <div className="admin-actions"><button disabled={busy}>Lưu điểm dừng</button>
              {stopId && !selectedStop?.everUsed && <button type="button" disabled={busy} onClick={() => { if (window.confirm('Xóa điểm dừng này?')) void run(async () => { await adminApi.deleteStop(stopId); setStopId(null); setStopForm(emptyStop) }, 'Đã xóa điểm dừng.') }}>Xóa</button>}</div>
          </form>
        </section>
        <section aria-labelledby="routes-heading">
          <h2 id="routes-heading">Tuyến</h2>
          <ul>{routes.map(route => <li key={route.id}><button type="button" onClick={() => selectRoute(route)}>{route.code} · {route.name} · {route.active ? 'Đang dùng' : 'Ngừng dùng'}</button></li>)}</ul>
          <button type="button" onClick={() => { setRouteId(null); setRouteForm(emptyRoute) }}>Thêm tuyến</button>
          <form onSubmit={event => { event.preventDefault(); void run(() => adminApi.saveRoute(routeId, routeForm), 'Đã lưu tuyến.') }}>
            <h3>{routeId ? 'Sửa tuyến' : 'Tạo tuyến'}</h3>
            <label>Mã tuyến<input required value={routeForm.code} disabled={!!selectedRoute?.everAssigned} onChange={event => setRouteForm({ ...routeForm, code: event.target.value })}/></label>
            <label>Tên tuyến<input required value={routeForm.name} onChange={event => setRouteForm({ ...routeForm, name: event.target.value })}/></label>
            <h4>Thứ tự điểm dừng</h4>
            <ol>{routeForm.stopIds.map((id, index) => <li key={id}>{stops.find(stop => stop.id === id)?.name || id}
              {!selectedRoute?.everAssigned && <span className="admin-actions"><button type="button" onClick={() => moveStop(index, -1)} disabled={index === 0}>Lên</button><button type="button" onClick={() => moveStop(index, 1)} disabled={index === routeForm.stopIds.length - 1}>Xuống</button><button type="button" onClick={() => setRouteForm({ ...routeForm, stopIds: routeForm.stopIds.filter(stopId => stopId !== id) })}>Bỏ</button></span>}</li>)}</ol>
            {!selectedRoute?.everAssigned && <label>Thêm điểm dừng<select value="" onChange={event => { if (event.target.value) setRouteForm({ ...routeForm, stopIds: [...routeForm.stopIds, event.target.value] }) }}><option value="">Chọn điểm dừng</option>{stops.filter(stop => stop.active && !routeForm.stopIds.includes(stop.id)).map(stop => <option value={stop.id} key={stop.id}>{stop.name}</option>)}</select></label>}
            {selectedRoute?.everAssigned && <p>Tuyến đã gán chuyến; thứ tự điểm dừng được giữ nguyên. Cần tạo tuyến mới để đổi hành trình.</p>}
            <label><input type="checkbox" checked={routeForm.active} onChange={event => setRouteForm({ ...routeForm, active: event.target.checked })}/> Đang hoạt động</label>
            <div className="admin-actions"><button disabled={busy || routeForm.stopIds.length < 2}>Lưu tuyến</button>
              {routeId && !selectedRoute?.everAssigned && <button type="button" disabled={busy} onClick={() => { if (window.confirm('Xóa tuyến này?')) void run(async () => { await adminApi.deleteRoute(routeId); setRouteId(null); setRouteForm(emptyRoute) }, 'Đã xóa tuyến.') }}>Xóa</button>}</div>
          </form>
        </section>
      </div>
    </main>
  </div>
}
