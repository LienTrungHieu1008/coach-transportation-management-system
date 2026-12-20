import { useEffect, useRef, useState } from 'react'
import { ApiClientError, apiRequest } from '../../shared/api/httpClient'
import { JourneyApiError, journeyApi } from '../../shared/api/journey'
import type { TripDetails } from '../../shared/api/journeyTypes'
import { UpcomingDeparturesPage } from './upcomingDepartures/UpcomingDeparturesPage'
import type { UpcomingItem } from './upcomingDepartures/upcomingDeparturesApi'
import './staffTripStatus.css'

const labels: Record<TripDetails['status'], string> = {
  Scheduled: 'Đã lên lịch',
  Departed: 'Đã khởi hành',
  Completed: 'Đã hoàn thành',
  Cancelled: 'Đã hủy',
}

const departureFormat = new Intl.DateTimeFormat('vi-VN', {
  timeZone: 'Asia/Ho_Chi_Minh', dateStyle: 'short', timeStyle: 'short', hourCycle: 'h23',
})

type StaffTripStatusPageProps = { initialTrip?: UpcomingItem; onBrowseTrips?: () => void }

export function StaffTripStatusPage({ initialTrip, onBrowseTrips }: StaffTripStatusPageProps) {
  const [selection, setSelection] = useState(initialTrip)
  const [revision, setRevision] = useState(0)
  const [refreshVersion, setRefreshVersion] = useState(0)
  return <section className="page-section wrap trip-status-page">
    <header className="trip-status-header"><div><h1>Trạng thái chuyến</h1><p>Xem thông tin chuyến trước khi xác nhận khởi hành, hoàn thành hoặc hủy.</p></div>
      {onBrowseTrips && <button className="outline-button" onClick={onBrowseTrips}>Danh sách chuyến</button>}</header>
    <UpcomingDeparturesPage picker initialTrip={initialTrip} refreshVersion={refreshVersion} onClearTrip={() => setSelection(undefined)} onPickTrip={trip => { setSelection(trip); setRevision(value => value + 1) }} />
    {selection && <TripStatusOperations key={`${selection.tripId}-${revision}`} initialTripId={selection.tripId} onUpdated={() => setRefreshVersion(value => value + 1)} />}
  </section>
}

function TripStatusOperations({ initialTripId, onUpdated }: { initialTripId: string; onUpdated: () => void }) {
  const [lookup, setLookup] = useState(initialTripId ? { id: initialTripId } : null)
  const [trip, setTrip] = useState<TripDetails | null>(null)
  const [cancellationReason, setCancellationReason] = useState('')
  const mounted = useRef(true)
  useEffect(() => { mounted.current = true; return () => { mounted.current = false } }, [])
  const cancellation = useRef<{ tripId: string; reason: string; operationId: string } | null>(null)
  const [updating, setUpdating] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const busy = lookup !== null || updating
  const firstStop = trip?.stops[0]
  const plannedDeparture = firstStop?.plannedDepartureTime

  useEffect(() => {
    if (!lookup) return
    const controller = new AbortController()
    journeyApi.getTripDetails(lookup.id, undefined, controller.signal).then(result => {
      if (!controller.signal.aborted) setTrip(result)
    }).catch(failure => {
      if (controller.signal.aborted) return
      setError(failure instanceof JourneyApiError && failure.status === 404
        ? 'Không tìm thấy chuyến. Hãy chọn chuyến từ danh sách.'
        : failure instanceof JourneyApiError ? failure.message : 'Không thể tải chuyến. Hãy thử lại.')
    }).finally(() => {
      if (!controller.signal.aborted) setLookup(null)
    })
    return () => controller.abort()
  }, [lookup])

  async function advance(reviewedTrip: TripDetails, next: 'Departed' | 'Completed' | 'Cancelled') {
    const reason = cancellationReason.trim()
    if (busy || (next === 'Cancelled' && !reason)) return
    if (next === 'Cancelled' && (cancellation.current?.tripId !== reviewedTrip.tripId ||
      cancellation.current.reason !== reason)) {
      cancellation.current = { tripId: reviewedTrip.tripId, reason, operationId: crypto.randomUUID() }
    }
    setUpdating(true)
    setError('')
    setNotice('')
    try {
      const updated = await apiRequest<{ tripId: string; status: typeof next }>(
        `/staff/trips/${encodeURIComponent(reviewedTrip.tripId)}/status`, {
          method: 'PATCH',
          body: {
            reviewedStatus: reviewedTrip.status,
            nextStatus: next,
            ...(next === 'Cancelled' ? { cancellationReason: reason, operationId: cancellation.current?.operationId } : {}),
          },
          guard: (value): value is { tripId: string; status: typeof next } =>
            typeof value === 'object' && value !== null &&
            'tripId' in value && value.tripId === reviewedTrip.tripId &&
            'status' in value && value.status === next,
        },
      )
      if (!mounted.current) return
      setTrip({ ...reviewedTrip, status: updated.status })
      onUpdated()
      setNotice(next === 'Cancelled'
        ? 'Đã hủy chuyến. Hệ thống ghi nhận yêu cầu hoàn 100% tiền vé cho các đặt chỗ đủ điều kiện.'
        : 'Đã cập nhật trạng thái chuyến.')
    } catch (failure) {
      if (failure instanceof ApiClientError && failure.body?.code === 'STATUS_CHANGED') {
        setTrip(null)
        setError('Trạng thái chuyến đã thay đổi. Chọn lại chuyến để tải lại trước khi thao tác.')
      } else {
        setError(failure instanceof Error ? failure.message : 'Không thể cập nhật chuyến.')
      }
    } finally {
      setUpdating(false)
    }
  }

  return (<div>
      {busy && <p className="trip-status-feedback" role="status">{updating ? 'Đang cập nhật trạng thái…' : 'Đang tải chuyến…'}</p>}
      {error && <p className="trip-status-feedback trip-status-error" role="alert">{error}</p>}
      {notice && <p className="trip-status-feedback trip-status-success" role="status">{notice}</p>}

      {trip && (
        <article className="trip-status-result" aria-labelledby="trip-status-route">
          <header className="trip-status-result-heading">
            <div>
              <p>Chuyến đã chọn</p>
              <h2 id="trip-status-route">{trip.route?.name ?? 'Chuyến xe'}</h2>
            </div>
            <div className="trip-status-badge" data-status={trip.status}>{labels[trip.status]}</div>
          </header>
          <div className="trip-status-result-body">
            <dl className="trip-status-facts">
              <div><dt>Điểm khởi hành</dt><dd>{firstStop?.stop.name ?? 'Chưa có thông tin'}</dd></div>
              <div><dt>Giờ khởi hành dự kiến (giờ Việt Nam)</dt><dd>{plannedDeparture
                ? <time dateTime={plannedDeparture}>{departureFormat.format(new Date(plannedDeparture))}</time>
                : 'Chưa có thông tin'}</dd></div>
              <div><dt>Loại xe</dt><dd>{trip.vehicle?.vehicleType ?? 'Chưa có thông tin'}</dd></div>
            </dl>
            {trip.status === 'Scheduled' && (
              <div className="trip-status-actions">
                <button type="button" className="primary-button" disabled={busy}
                  onClick={() => void advance(trip, 'Departed')}>Khởi hành</button>
                <details className="trip-status-cancellation">
                  <summary>Hủy chuyến</summary>
                  <form className="handoff-form" onSubmit={event => {
                    event.preventDefault()
                    void advance(trip, 'Cancelled')
                  }}>
                    <p>Hệ thống sẽ hủy các đặt chỗ và vé bị ảnh hưởng, đồng thời ghi nhận yêu cầu hoàn 100% tiền vé cho các đặt chỗ đủ điều kiện.</p>
                    <div className="field">
                      <label htmlFor="staff-trip-cancellation-reason">Lý do hủy chuyến</label>
                      <input id="staff-trip-cancellation-reason" required value={cancellationReason}
                        disabled={busy} onChange={event => setCancellationReason(event.target.value)} />
                    </div>
                    <button type="submit" className="outline-button"
                      disabled={busy || !cancellationReason.trim()}>Xác nhận hủy chuyến</button>
                  </form>
                </details>
              </div>
            )}
            {trip.status === 'Departed' && (
              <button type="button" className="primary-button" disabled={busy}
                onClick={() => void advance(trip, 'Completed')}>Hoàn thành</button>
            )}
            {(trip.status === 'Completed' || trip.status === 'Cancelled') && (
              <p className="trip-status-terminal">Trạng thái này là trạng thái cuối của chuyến.</p>
            )}
          </div>
        </article>
      )}
    </div>
  )
}
