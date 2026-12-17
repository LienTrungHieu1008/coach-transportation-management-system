import { useRef, useState, type FormEvent } from 'react'
import { ApiClientError, apiRequest } from '../../shared/api/httpClient'
import { journeyApi } from '../../shared/api/journey'
import type { TripDetails } from '../../shared/api/journeyTypes'

const labels: Record<TripDetails['status'], string> = {
  Scheduled: 'Chờ khởi hành',
  Departed: 'Đã khởi hành',
  Completed: 'Đã hoàn thành',
  Cancelled: 'Đã hủy',
}

export function StaffTripStatusPage() {
  const [tripId, setTripId] = useState('')
  const [trip, setTrip] = useState<TripDetails | null>(null)
  const [cancellationReason, setCancellationReason] = useState('')
  const cancellation = useRef<{ tripId: string; reason: string; operationId: string } | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')

  async function load(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const id = tripId.trim().toLowerCase()
    if (!id || busy) return
    setBusy(true)
    setTrip(null)
    setCancellationReason('')
    setError('')
    setNotice('')
    try {
      setTrip(await journeyApi.getTripDetails(id))
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Không thể tải chuyến.')
    } finally {
      setBusy(false)
    }
  }

  async function advance(reviewedTrip: TripDetails, next: 'Departed' | 'Completed' | 'Cancelled') {
    const reason = cancellationReason.trim()
    if (busy || (next === 'Cancelled' && !reason)) return
    if (next === 'Cancelled' && (cancellation.current?.tripId !== reviewedTrip.tripId ||
      cancellation.current.reason !== reason)) {
      cancellation.current = { tripId: reviewedTrip.tripId, reason, operationId: crypto.randomUUID() }
    }
    setBusy(true)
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
      setTrip({ ...reviewedTrip, status: updated.status })
      setNotice('Đã cập nhật trạng thái chuyến.')
    } catch (failure) {
      if (failure instanceof ApiClientError && failure.body?.code === 'STATUS_CHANGED') {
        setTrip(null)
        setError('Trạng thái chuyến đã thay đổi. Bấm Xem chuyến để tải lại trước khi thao tác.')
      } else {
        setError(failure instanceof Error ? failure.message : 'Không thể cập nhật chuyến.')
      }
    } finally {
      setBusy(false)
    }
  }

  return (
    <section className="page-section">
      <div className="panel handoff-card">
        <h1>Cập nhật trạng thái chuyến</h1>
        <form className="handoff-form" onSubmit={load}>
          <div className="field">
            <label htmlFor="staff-trip-id">Mã chuyến (UUID)</label>
            <input id="staff-trip-id" required value={tripId} disabled={busy} onChange={event => {
              setTripId(event.target.value)
              setTrip(null)
              setError('')
              setNotice('')
            }} />
          </div>
          <button type="submit" className="primary-button" disabled={busy}>Xem chuyến</button>
        </form>
        {busy && <p role="status">Đang xử lý…</p>}
        {error && <p className="form-notice" role="alert">{error}</p>}
        {notice && <p className="state-message" role="status">{notice}</p>}
        {trip && (
          <div>
            <h2>{trip.route?.name ?? 'Chuyến xe'}</h2>
            <p>Trạng thái: <strong>{labels[trip.status]}</strong></p>
            {trip.status === 'Scheduled' && (
              <>
                <button type="button" className="primary-button" disabled={busy}
                  onClick={() => void advance(trip, 'Departed')}>Khởi hành</button>
                <form className="handoff-form" onSubmit={event => {
                  event.preventDefault()
                  void advance(trip, 'Cancelled')
                }}>
                  <div className="field">
                    <label htmlFor="staff-trip-cancellation-reason">Lý do hủy chuyến</label>
                    <input id="staff-trip-cancellation-reason" required value={cancellationReason}
                      disabled={busy} onChange={event => setCancellationReason(event.target.value)} />
                  </div>
                  <button type="submit" className="outline-button"
                    disabled={busy || !cancellationReason.trim()}>Xác nhận hủy chuyến</button>
                </form>
              </>
            )}
            {trip.status === 'Departed' && (
              <button type="button" className="primary-button" disabled={busy}
                onClick={() => void advance(trip, 'Completed')}>Hoàn thành</button>
            )}
          </div>
        )}
      </div>
    </section>
  )
}
