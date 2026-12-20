import { useCallback, useEffect, useState } from 'react'
import { ApiClientError } from '../../shared/api/httpClient'
import { vehicleApi, type SeatPosition, type VehicleDetail, type VehicleInput, type VehicleSummary, type VehicleTemplate } from './vehicleApi'
import './admin.css'
import './adminVehicle.css'

const emptyForm: VehicleInput = { vehicleCode: '', licensePlate: '', templateCode: '' }

function errorMessage(error: unknown) {
  if (error instanceof ApiClientError) {
    switch (error.body?.code) {
      case 'VEHICLE_LICENSE_PLATE_CONFLICT': return 'Biển số xe đã tồn tại. Vui lòng nhập biển số khác.'
      case 'VEHICLE_LAYOUT_IMMUTABLE': return 'Xe đã được gán chuyến. Không thể đổi mẫu ghế. Hãy tải lại danh sách.'
      case 'VEHICLE_REFERENCED': return 'Xe đã được gán chuyến. Không thể xóa. Hãy tải lại danh sách.'
      case 'VEHICLE_NOT_FOUND': return 'Xe không còn tồn tại. Hãy tải lại danh sách.'
      case 'INVALID_VEHICLE_TEMPLATE': return 'Hãy chọn mẫu ghế hợp lệ.'
      case 'INVALID_REQUEST':
        if (error.body.fieldErrors.some(field => field.field === 'vehicleCode')) {
          return 'Mã xe không hợp lệ hoặc đã tồn tại. Hãy kiểm tra lại.'
        }
        return 'Thông tin xe không hợp lệ. Hãy kiểm tra các trường đã nhập.'
    }
  }
  return error instanceof Error ? error.message : 'Không thể hoàn tất yêu cầu. Hãy thử lại.'
}

function SeatLayout({ seats, capacity }: { seats: SeatPosition[]; capacity: number }) {
  const decks = [...new Set(seats.map(seat => seat.deck))].sort((a, b) => a - b)
  return <div className="vehicle-layout" aria-label="Sơ đồ ghế">
    <h3>Sơ đồ ghế · {capacity} chỗ</h3>
    {decks.map(deck => {
      const positions = seats.filter(seat => seat.deck === deck)
      const columns = Math.max(...positions.map(seat => seat.column)) + 1
      return <div className="vehicle-deck" key={deck}>
        <p>{decks.length > 1 ? `Tầng ${deck + 1}` : 'Khoang hành khách'}</p>
        <div className="vehicle-front">Đầu xe</div>
        <div className="vehicle-seats" style={{ gridTemplateColumns: `repeat(${columns}, minmax(0, 1fr))` }}>
          {positions.map(seat => <span key={seat.label} className="vehicle-seat"
            style={{ gridRow: seat.row + 1, gridColumn: seat.column + 1 }}>{seat.label}</span>)}
        </div>
      </div>
    })}
  </div>
}

export function AdminVehiclePage() {
  const [vehicles, setVehicles] = useState<VehicleSummary[]>([])
  const [templates, setTemplates] = useState<VehicleTemplate[]>([])
  const [selected, setSelected] = useState<VehicleDetail | null>(null)
  const [form, setForm] = useState<VehicleInput>(emptyForm)
  const [active, setActive] = useState(true)
  const [editing, setEditing] = useState(false)
  const [loading, setLoading] = useState(true)
  const [busy, setBusy] = useState(false)
  const [listError, setListError] = useState('')
  const [formError, setFormError] = useState('')
  const [message, setMessage] = useState('')
  const [reloadRequest, setReloadRequest] = useState<{ vehicleId: string | null }>({ vehicleId: null })

  const showDetail = useCallback((detail: VehicleDetail) => {
    setSelected(detail)
    setForm({ vehicleCode: detail.vehicleCode, licensePlate: detail.licensePlate, templateCode: detail.templateCode })
    setActive(detail.isActive)
    setEditing(true)
  }, [])

  useEffect(() => {
    const controller = new AbortController()
    async function load() {
      try {
        const [list, catalog] = await Promise.all([
          vehicleApi.list(controller.signal), vehicleApi.templates(controller.signal),
        ])
        if (controller.signal.aborted) return
        setVehicles(list)
        setTemplates(catalog)
        const id = reloadRequest.vehicleId
        if (id) {
          let detail: VehicleDetail | null = null
          if (list.some(vehicle => vehicle.vehicleId === id)) {
            try {
              detail = await vehicleApi.detail(id, controller.signal)
            } catch (error) {
              if (!(error instanceof ApiClientError) || error.body?.code !== 'VEHICLE_NOT_FOUND') throw error
            }
          }
          if (controller.signal.aborted) return
          if (detail) {
            showDetail(detail)
            setVehicles(list.map(vehicle => vehicle.vehicleId === id ? detail : vehicle))
          } else {
            setVehicles(list.filter(vehicle => vehicle.vehicleId !== id))
            setSelected(null)
            setForm(emptyForm)
            setEditing(false)
            setMessage('Xe không còn tồn tại. Danh sách đã được cập nhật.')
          }
        }
      } catch (error) {
        if (!controller.signal.aborted) setListError(errorMessage(error))
      } finally {
        if (!controller.signal.aborted) setLoading(false)
      }
    }
    void load()
    return () => controller.abort()
  }, [reloadRequest, showDetail])

  function reload() {
    setListError('')
    setFormError('')
    setMessage('')
    setLoading(true)
    setReloadRequest({ vehicleId: selected?.vehicleId ?? null })
  }

  function startCreate() {
    setSelected(null)
    setForm(emptyForm)
    setActive(true)
    setEditing(true)
    setFormError('')
    setMessage('')
  }

  async function openVehicle(id: string) {
    setBusy(true)
    setEditing(false)
    setSelected(null)
    setFormError('')
    setMessage('')
    try { showDetail(await vehicleApi.detail(id)) }
    catch (error) { setFormError(errorMessage(error)) }
    finally { setBusy(false) }
  }

  const changes = selected ? {
    ...(form.vehicleCode !== selected.vehicleCode ? { vehicleCode: form.vehicleCode } : {}),
    ...(form.licensePlate !== selected.licensePlate ? { licensePlate: form.licensePlate } : {}),
    ...(active !== selected.isActive ? { isActive: active } : {}),
    ...(form.templateCode !== selected.templateCode && !selected.everAssignedToTrip ? { templateCode: form.templateCode } : {}),
  } : null
  const canSave = changes === null || Object.keys(changes).length > 0

  async function save() {
    if (!canSave) return
    if (selected && !window.confirm(active !== selected.isActive && !active
      ? 'Ngừng hoạt động xe? Xe sẽ không thể được gán chuyến mới. Các chuyến và vé hiện có được giữ lại.'
      : 'Xác nhận lưu thay đổi xe?')) return
    setBusy(true)
    setFormError('')
    setMessage('')
    try {
      const detail = selected && changes
        ? await vehicleApi.update(selected.vehicleId, changes)
        : await vehicleApi.create(form)
      showDetail(detail)
      setVehicles(current => current.some(vehicle => vehicle.vehicleId === detail.vehicleId)
        ? current.map(vehicle => vehicle.vehicleId === detail.vehicleId ? detail : vehicle)
        : [...current, detail])
      setMessage('Đã lưu xe.')
    } catch (error) {
      setFormError(errorMessage(error))
    } finally { setBusy(false) }
  }

  async function remove() {
    if (!selected || selected.everAssignedToTrip || !window.confirm('Xóa vĩnh viễn xe chưa từng gán chuyến này?')) return
    setBusy(true)
    setFormError('')
    setMessage('')
    try {
      await vehicleApi.remove(selected.vehicleId)
      setVehicles(current => current.filter(vehicle => vehicle.vehicleId !== selected.vehicleId))
      setSelected(null)
      setEditing(false)
      setMessage('Đã xóa xe.')
    } catch (error) { setFormError(errorMessage(error)) }
    finally { setBusy(false) }
  }

  const layout = selected && selected.templateCode === form.templateCode
    ? selected : templates.find(template => template.templateCode === form.templateCode)
  const activeCount = vehicles.filter(vehicle => vehicle.isActive).length
  const inactiveCount = vehicles.length - activeCount

  return (
    <section className="admin-shell vehicle-admin" aria-label="Quản lý xe">
      <header className="adm-header">
        <div className="adm-header-copy">
          <h1>Quản lý xe và sơ đồ ghế</h1>
          <p className="adm-subtitle">
            Quản lý hồ sơ phương tiện, trạng thái khai thác và kiểm tra trực quan sơ đồ ghế theo từng mẫu xe.
          </p>
        </div>
      </header>

      {!loading && !listError && (
        <div className="adm-kpi-grid" aria-label="Thống kê đội xe">
          <div className="adm-kpi-card is-accent">
            <span className="adm-kpi-label">Tổng số xe</span>
            <strong className="adm-kpi-value">{vehicles.length}</strong>
          </div>
          <div className="adm-kpi-card is-success">
            <span className="adm-kpi-label">Xe đang khai thác</span>
            <strong className="adm-kpi-value">{activeCount}</strong>
          </div>
          <div className={`adm-kpi-card ${inactiveCount > 0 ? 'is-warning' : ''}`}>
            <span className="adm-kpi-label">Xe tạm ngừng</span>
            <strong className="adm-kpi-value">{inactiveCount}</strong>
          </div>
          <div className="adm-kpi-card is-info">
            <span className="adm-kpi-label">Mẫu sơ đồ ghế</span>
            <strong className="adm-kpi-value">{templates.length}</strong>
          </div>
        </div>
      )}

      {message && <p role="status" className="admin-message">{message}</p>}

      {loading ? (
        <section className="adm-card">
          <div className="adm-card-body">
            <p role="status" className="adm-hint">Đang tải danh sách xe và mẫu ghế…</p>
          </div>
        </section>
      ) : listError ? (
        <div role="alert" className="adm-alert">
          <span>{listError}</span>
          <button type="button" className="adm-btn adm-btn-secondary adm-btn-sm" onClick={reload}>
            Tải lại
          </button>
        </div>
      ) : (
        <div className="vehicle-grid">
          <section className="adm-card" aria-labelledby="vehicle-list-heading">
            <div className="adm-card-head vehicle-list-header">
              <h2 id="vehicle-list-heading">Danh sách xe ({vehicles.length})</h2>
              <div className="admin-actions">
                <button type="button" className="adm-btn adm-btn-secondary adm-btn-sm" disabled={busy} onClick={reload}>
                  Tải lại
                </button>
                <button type="button" className="adm-btn adm-btn-volt adm-btn-sm" disabled={busy} onClick={startCreate}>
                  Thêm xe
                </button>
              </div>
            </div>
            <div className="adm-card-body">
              {!vehicles.length && (
                <p className="adm-empty">Chưa có xe. Chọn Thêm xe để bắt đầu.</p>
              )}
              {vehicles.length > 0 && (
                <ul className="vehicle-list">
                  {vehicles.map(vehicle => (
                    <li key={vehicle.vehicleId}>
                      <button
                        type="button"
                        disabled={busy}
                        aria-pressed={editing && selected?.vehicleId === vehicle.vehicleId}
                        onClick={() => void openVehicle(vehicle.vehicleId)}
                      >
                        <strong>{vehicle.licensePlate}</strong>
                        <span className="vehicle-list-cap">{vehicle.capacity} chỗ</span>
                        <span className="vehicle-list-code">{vehicle.vehicleCode}</span>
                        <span className={vehicle.isActive ? 'vehicle-active' : 'vehicle-inactive'}>
                          {vehicle.isActive ? 'Hoạt động' : 'Ngừng hoạt động'}
                        </span>
                      </button>
                    </li>
                  ))}
                </ul>
              )}
            </div>
          </section>

          <section className="adm-card" aria-label="Chi tiết xe">
            <div className="adm-card-head">
              <div className="adm-card-title-group">
                <h2>{editing ? (selected ? 'Chi tiết và sửa xe' : 'Thêm xe') : 'Chi tiết xe'}</h2>
                {editing && selected && (
                  <span className={`adm-badge ${selected.isActive ? 'is-active' : 'is-neutral'}`}>
                    {selected.licensePlate}
                  </span>
                )}
              </div>
            </div>

            <div className="adm-card-body">
              {busy && !editing && <p role="status" className="adm-hint">Đang tải chi tiết xe…</p>}
              {formError && <p role="alert" className="vehicle-error">{formError}</p>}
              {editing ? (
                <div className="vehicle-editor">
                  <form className="adm-form" onSubmit={event => { event.preventDefault(); void save() }}>
                    <fieldset disabled={busy}>
                      <label className="adm-field">
                        Mã xe
                        <input
                          required
                          placeholder="VD: BUS-01"
                          value={form.vehicleCode}
                          onChange={event => setForm({ ...form, vehicleCode: event.target.value })}
                        />
                      </label>
                      <label className="adm-field">
                        Biển số
                        <input
                          required
                          placeholder="VD: 29A-123.45"
                          value={form.licensePlate}
                          onChange={event => setForm({ ...form, licensePlate: event.target.value })}
                        />
                      </label>
                      <label className="adm-field">
                        Mẫu ghế
                        <select
                          required
                          disabled={selected?.everAssignedToTrip}
                          value={form.templateCode}
                          onChange={event => setForm({ ...form, templateCode: event.target.value })}
                        >
                          <option value="">Chọn mẫu ghế</option>
                          {selected && !templates.some(template => template.templateCode === selected.templateCode) && (
                            <option value={selected.templateCode}>
                              {selected.templateCode} ({selected.capacity} chỗ)
                            </option>
                          )}
                          {[...templates]
                            .sort((a, b) => a.capacity - b.capacity)
                            .map(template => (
                              <option key={template.templateCode} value={template.templateCode}>
                                {template.displayName}
                              </option>
                            ))}
                        </select>
                      </label>

                      {selected?.everAssignedToTrip && (
                        <p className="adm-notice-lock">
                          Xe đã từng gán chuyến. Mẫu ghế được khóa và xe không thể xóa.
                        </p>
                      )}

                      {selected ? (
                        <label className="vehicle-status-control">
                          <input
                            type="checkbox"
                            checked={active}
                            onChange={event => setActive(event.target.checked)}
                          />
                          <span>Hoạt động</span>
                        </label>
                      ) : (
                        <p className="adm-hint">Xe mới sẽ được đưa vào hoạt động.</p>
                      )}

                      <div className="admin-actions">
                        <button type="submit" className="adm-btn adm-btn-primary" disabled={!canSave}>
                          {busy ? 'Đang xử lý…' : 'Lưu xe'}
                        </button>
                        {selected && !selected.everAssignedToTrip && (
                          <button type="button" className="adm-btn adm-btn-danger" onClick={() => void remove()}>
                            Xóa xe
                          </button>
                        )}
                      </div>
                    </fieldset>
                  </form>

                  {layout ? (
                    <SeatLayout seats={layout.seats} capacity={layout.capacity} />
                  ) : (
                    <p className="adm-empty">Chọn mẫu ghế để xem sơ đồ.</p>
                  )}
                </div>
              ) : (
                !busy && <p className="adm-empty">Chọn xe để xem chi tiết hoặc thêm xe mới.</p>
              )}
            </div>
          </section>
        </div>
      )}
    </section>
  )
}
