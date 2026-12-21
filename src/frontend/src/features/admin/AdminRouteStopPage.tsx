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
  const [kpiState, setKpiState] = useState<'loading' | 'ready' | 'error'>('loading')
  const [busy, setBusy] = useState(false)

  async function reload() {
    const [nextStops, nextRoutes] = await Promise.all([adminApi.stops(), adminApi.routes()]).catch(error => {
      setKpiState('error')
      throw error
    })
    setKpiState('ready')
    setStops(nextStops); setRoutes(nextRoutes)
  }
  useEffect(() => {
    void Promise.all([adminApi.stops(), adminApi.routes()])
      .then(([nextStops, nextRoutes]) => { setStops(nextStops); setRoutes(nextRoutes); setKpiState('ready') })
      .catch(error => {
        setKpiState('error')
        setMessage((error as Error).message)
      })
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
  const activeStopCount = stops.filter(stop => stop.active).length
  const activeRouteCount = routes.filter(route => route.active).length

  const kpiPlaceholder = kpiState === 'loading' ? 'Đang tải…' : 'Chưa có dữ liệu'
  return (
    <section className="admin-shell" aria-label="Route and Stop management">
      <header className="adm-header">
        <div className="adm-header-copy">
          <h1>Quản lý tuyến và điểm dừng</h1>
          <p className="adm-subtitle">
            Thiết lập danh mục điểm đón/trả và sắp xếp thứ tự hành trình cho từng tuyến xe.
          </p>
        </div>
      </header>

      <div className="adm-kpi-grid" aria-label="Thống kê tuyến và điểm dừng">
        <div className="adm-kpi-card is-info">
          <span className="adm-kpi-label">Tổng điểm dừng</span>
          <strong className="adm-kpi-value">{kpiState === 'ready' ? stops.length : kpiPlaceholder}</strong>
        </div>
        <div className="adm-kpi-card is-success">
          <span className="adm-kpi-label">Điểm dừng hoạt động</span>
          <strong className="adm-kpi-value">{kpiState === 'ready' ? activeStopCount : kpiPlaceholder}</strong>
        </div>
        <div className="adm-kpi-card is-accent">
          <span className="adm-kpi-label">Tổng số tuyến</span>
          <strong className="adm-kpi-value">{kpiState === 'ready' ? routes.length : kpiPlaceholder}</strong>
        </div>
        <div className="adm-kpi-card is-success">
          <span className="adm-kpi-label">Tuyến đang khai thác</span>
          <strong className="adm-kpi-value">{kpiState === 'ready' ? activeRouteCount : kpiPlaceholder}</strong>
        </div>
      </div>

      {message && <p role="status" className="admin-message">{message}</p>}

      <div className="adm-split-balanced">
        <section className="adm-card" aria-labelledby="stops-heading">
          <div className="adm-card-head">
            <div className="adm-card-title-group">
              <h2 id="stops-heading">Điểm dừng</h2>
              <span className="adm-count-pill">{stops.length}</span>
            </div>
            <button
              type="button"
              className="adm-btn adm-btn-secondary adm-btn-sm"
              onClick={() => { setStopId(null); setStopForm(emptyStop) }}
            >
              Thêm điểm dừng
            </button>
          </div>

          <div className="adm-card-body">
            {stops.length > 0 ? (
              <ul className="adm-item-list">
                {stops.map(stop => (
                  <li key={stop.id}>
                    <button
                      type="button"
                      className={`adm-item-btn ${stopId === stop.id ? 'is-selected' : ''}`}
                      onClick={() => selectStop(stop)}
                    >
                      <span className="adm-item-main">
                        <span className="adm-item-title">{stop.name}</span>
                        {stop.address && <span className="adm-item-sub">{stop.address}</span>}
                      </span>
                      <span className={`adm-badge ${stop.active ? 'is-active' : 'is-neutral'}`}>
                        {stop.active ? 'Đang dùng' : 'Ngừng dùng'}
                      </span>
                    </button>
                  </li>
                ))}
              </ul>
            ) : (
              <p className="adm-empty">Chưa có điểm dừng nào. Điền thông tin bên dưới để tạo mới.</p>
            )}

            <hr className="adm-divider" />

            <form
              className="adm-form"
              onSubmit={event => {
                event.preventDefault()
                void run(() => adminApi.saveStop(stopId, stopForm), 'Đã lưu điểm dừng.')
              }}
            >
              <h3 className="adm-form-title">{stopId ? 'Sửa điểm dừng' : 'Tạo điểm dừng'}</h3>
              <label className="adm-field">
                Tên
                <input
                  required
                  placeholder="VD: Bến xe Miền Đông"
                  value={stopForm.name}
                  disabled={!!selectedStop?.everUsed}
                  onChange={event => setStopForm({ ...stopForm, name: event.target.value })}
                />
              </label>
              <label className="adm-field">
                Địa chỉ
                <input
                  required
                  placeholder="Nhập địa chỉ điểm dừng"
                  value={stopForm.address}
                  disabled={!!selectedStop?.everUsed}
                  onChange={event => setStopForm({ ...stopForm, address: event.target.value })}
                />
              </label>
              <label className="adm-check-row">
                <input
                  type="checkbox"
                  checked={stopForm.active}
                  onChange={event => setStopForm({ ...stopForm, active: event.target.checked })}
                />
                <span>Đang hoạt động</span>
              </label>
              {selectedStop?.everUsed && (
                <p className="adm-notice-lock">
                  Tên và địa chỉ đã được dùng trong tuyến, chỉ có thể đổi trạng thái hoạt động.
                </p>
              )}
              <div className="admin-actions">
                <button className="adm-btn adm-btn-primary" disabled={busy}>Lưu điểm dừng</button>
                {stopId && !selectedStop?.everUsed && (
                  <button
                    type="button"
                    className="adm-btn adm-btn-danger"
                    disabled={busy}
                    onClick={() => {
                      if (window.confirm('Xóa điểm dừng này?')) {
                        void run(async () => {
                          await adminApi.deleteStop(stopId)
                          setStopId(null)
                          setStopForm(emptyStop)
                        }, 'Đã xóa điểm dừng.')
                      }
                    }}
                  >
                    Xóa
                  </button>
                )}
              </div>
            </form>
          </div>
        </section>

        <section className="adm-card" aria-labelledby="routes-heading">
          <div className="adm-card-head">
            <div className="adm-card-title-group">
              <h2 id="routes-heading">Tuyến</h2>
              <span className="adm-count-pill">{routes.length}</span>
            </div>
            <button
              type="button"
              className="adm-btn adm-btn-secondary adm-btn-sm"
              onClick={() => { setRouteId(null); setRouteForm(emptyRoute) }}
            >
              Thêm tuyến
            </button>
          </div>

          <div className="adm-card-body">
            {routes.length > 0 ? (
              <ul className="adm-item-list">
                {routes.map(route => (
                  <li key={route.id}>
                    <button
                      type="button"
                      className={`adm-item-btn ${routeId === route.id ? 'is-selected' : ''}`}
                      onClick={() => selectRoute(route)}
                    >
                      <span className="adm-item-main">
                        <span className="adm-item-title">
                          <span className="adm-mono">{route.code}</span> · {route.name}
                        </span>
                        <span className="adm-item-sub">{route.stops.length} điểm dừng</span>
                      </span>
                      <span className={`adm-badge ${route.active ? 'is-active' : 'is-neutral'}`}>
                        {route.active ? 'Đang dùng' : 'Ngừng dùng'}
                      </span>
                    </button>
                  </li>
                ))}
              </ul>
            ) : (
              <p className="adm-empty">Chưa có tuyến nào. Tạo điểm dừng trước rồi thiết lập tuyến bên dưới.</p>
            )}

            <hr className="adm-divider" />

            <form
              className="adm-form"
              onSubmit={event => {
                event.preventDefault()
                void run(() => adminApi.saveRoute(routeId, routeForm), 'Đã lưu tuyến.')
              }}
            >
              <h3 className="adm-form-title">{routeId ? 'Sửa tuyến' : 'Tạo tuyến'}</h3>

              <div className="adm-form-row">
                <label className="adm-field">
                  Mã tuyến
                  <input
                    required
                    placeholder="VD: HN-DN"
                    value={routeForm.code}
                    disabled={!!selectedRoute?.everAssigned}
                    onChange={event => setRouteForm({ ...routeForm, code: event.target.value })}
                  />
                </label>
                <label className="adm-field">
                  Tên tuyến
                  <input
                    required
                    placeholder="VD: Hà Nội - Đà Nẵng"
                    value={routeForm.name}
                    onChange={event => setRouteForm({ ...routeForm, name: event.target.value })}
                  />
                </label>
              </div>

              <div className="adm-form">
                <h4 className="adm-form-title">Thứ tự điểm dừng</h4>
                {routeForm.stopIds.length > 0 ? (
                  <ol className="adm-sequence-list">
                    {routeForm.stopIds.map((id, index) => (
                      <li key={id} className="adm-sequence-item">
                        <span className="adm-sequence-label">
                          <span className="adm-step-num" aria-hidden="true">{index + 1}</span>
                          <span>{stops.find(stop => stop.id === id)?.name || id}</span>
                        </span>
                        {!selectedRoute?.everAssigned && (
                          <span className="admin-actions">
                            <button
                              type="button"
                              className="adm-btn adm-btn-secondary adm-btn-sm"
                              onClick={() => moveStop(index, -1)}
                              disabled={index === 0}
                            >
                              Lên
                            </button>
                            <button
                              type="button"
                              className="adm-btn adm-btn-secondary adm-btn-sm"
                              onClick={() => moveStop(index, 1)}
                              disabled={index === routeForm.stopIds.length - 1}
                            >
                              Xuống
                            </button>
                            <button
                              type="button"
                              className="adm-btn adm-btn-danger adm-btn-sm"
                              onClick={() => setRouteForm({
                                ...routeForm,
                                stopIds: routeForm.stopIds.filter(stopId => stopId !== id),
                              })}
                            >
                              Bỏ
                            </button>
                          </span>
                        )}
                      </li>
                    ))}
                  </ol>
                ) : (
                  <p className="adm-hint">Chọn ít nhất 2 điểm dừng bên dưới để tạo hành trình tuyến.</p>
                )}

                {!selectedRoute?.everAssigned && (
                  <label className="adm-field">
                    Thêm điểm dừng
                    <select
                      value=""
                      onChange={event => {
                        if (event.target.value) {
                          setRouteForm({ ...routeForm, stopIds: [...routeForm.stopIds, event.target.value] })
                        }
                      }}
                    >
                      <option value="">Chọn điểm dừng</option>
                      {stops
                        .filter(stop => stop.active && !routeForm.stopIds.includes(stop.id))
                        .map(stop => <option value={stop.id} key={stop.id}>{stop.name}</option>)}
                    </select>
                  </label>
                )}

                {selectedRoute?.everAssigned && (
                  <p className="adm-notice-lock">
                    Tuyến đã gán chuyến; thứ tự điểm dừng được giữ nguyên. Cần tạo tuyến mới để đổi hành trình.
                  </p>
                )}
              </div>

              <label className="adm-check-row">
                <input
                  type="checkbox"
                  checked={routeForm.active}
                  onChange={event => setRouteForm({ ...routeForm, active: event.target.checked })}
                />
                <span>Đang hoạt động</span>
              </label>

              <div className="admin-actions">
                <button className="adm-btn adm-btn-primary" disabled={busy || routeForm.stopIds.length < 2}>
                  Lưu tuyến
                </button>
                {routeId && !selectedRoute?.everAssigned && (
                  <button
                    type="button"
                    className="adm-btn adm-btn-danger"
                    disabled={busy}
                    onClick={() => {
                      if (window.confirm('Xóa tuyến này?')) {
                        void run(async () => {
                          await adminApi.deleteRoute(routeId)
                          setRouteId(null)
                          setRouteForm(emptyRoute)
                        }, 'Đã xóa tuyến.')
                      }
                    }}
                  >
                    Xóa
                  </button>
                )}
              </div>
            </form>
          </div>
        </section>
      </div>
    </section>
  )
}
