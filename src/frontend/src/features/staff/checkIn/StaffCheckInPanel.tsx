import { useEffect, useRef, useState, type FormEvent, type RefObject } from 'react'
import { JourneyIcon } from '../../journey/JourneyIcon'
import { isAbortError } from '../../../shared/api/httpClient'
import { getUpcomingDepartures, vietnamToday, type UpcomingItem } from '../upcomingDepartures/upcomingDeparturesApi'
import {
  checkEligibility, confirmCheckIn, getBookingTickets, validateCode, validateTripId,
  type BookingTickets, type CheckInResult, type Eligibility,
} from './staffCheckInApi'
import { checkInProblem, formatDateTime, formatTime, ticketLabels, tripLabels, type Problem } from './staffCheckInLabels'
import { Notice } from './StaffLookupPanel'
import { StatusChip } from './StatusChip'

type CodeKind = 'ticketCode' | 'bookingReference'
type Stage =
  | { kind: 'idle' }
  | { kind: 'busy'; message: string }
  | { kind: 'tickets'; data: BookingTickets }
  | { kind: 'review'; facts: Eligibility }
  | { kind: 'saving'; facts: Eligibility }
  | { kind: 'done'; result: CheckInResult; facts: Eligibility }
  | { kind: 'problem'; problem: Problem }
  | { kind: 'declined'; ticketCode: string }

/**
 * A Trip handed over from S01 or a Ticket from S02. The page remounts this panel with `key={nonce}` for each
 * handoff, so the form starts from it and C01 runs once; check-in itself still needs Staff confirmation.
 */
export type CheckInHandoff = { tripId: string; ticketCode?: string; nonce: number }

const MANUAL = '__manual__'

function addDays(isoDate: string, days: number): string {
  const [year, month, day] = isoDate.split('-').map(Number)
  const date = new Date(Date.UTC(year, month - 1, day + days))
  return date.toISOString().slice(0, 10)
}

export type StaffCheckInPanelProps = {
  handoff: CheckInHandoff | null
  onAccessLost?: (status: 401 | 403) => void
}

/** UC-S03 Check In Passenger, including UC-C01 before review and again (server side) before saving. */
export function StaffCheckInPanel({ handoff, onAccessLost }: StaffCheckInPanelProps) {
  const handoffTrip = handoff?.tripId.toLowerCase() ?? null
  const handoffTicket = handoff?.ticketCode ?? null
  const [trips, setTrips] = useState<UpcomingItem[]>([])
  const [tripChoice, setTripChoice] = useState<string>(handoffTrip ? MANUAL : '')
  const [manualTrip, setManualTrip] = useState(handoffTrip ?? '')
  const [codeKind, setCodeKind] = useState<CodeKind>('ticketCode')
  const [code, setCode] = useState(handoffTicket ?? '')
  const [errors, setErrors] = useState<{ trip?: string; code?: string }>({})
  const [stage, setStage] = useState<Stage>(handoffTicket
    ? { kind: 'busy', message: 'Đang kiểm tra điều kiện check-in của vé…' } : { kind: 'idle' })
  const [activeTrip, setActiveTrip] = useState<string | null>(handoffTicket ? handoffTrip : null)
  const request = useRef<AbortController | null>(null)
  const manualRef = useRef(manualTrip)
  useEffect(() => { manualRef.current = manualTrip }, [manualTrip])
  const reviewHeading = useRef<HTMLHeadingElement>(null)
  const accessLost = useRef(onAccessLost)
  useEffect(() => { accessLost.current = onAccessLost }, [onAccessLost])

  // Trips leaving today or tomorrow (Vietnam time) from S01, so Staff can pick instead of typing a UUID.
  useEffect(() => {
    const controller = new AbortController()
    const today = vietnamToday()
    getUpcomingDepartures({ fromDate: today, toDate: addDays(today, 1), routeId: null, status: null }, controller.signal)
      .then(data => {
        setTrips(data.items)
        // Show a typed or handed-over Trip as the matching list entry once the list arrives.
        const typed = manualRef.current.trim().toLowerCase()
        setTripChoice(choice => choice === MANUAL && data.items.some(trip => trip.tripId === typed) ? typed : choice)
      })
      .catch(() => { /* Manual Trip ID stays available. */ })
    return () => controller.abort()
  }, [])

  useEffect(() => () => request.current?.abort(), [])
  useEffect(() => {
    if (stage.kind === 'review' || stage.kind === 'done') reviewHeading.current?.focus()
  }, [stage.kind])

  const selectedTrip = tripChoice && tripChoice !== MANUAL ? tripChoice : manualTrip.trim().toLowerCase()

  function begin(): AbortController {
    request.current?.abort()
    const controller = new AbortController()
    request.current = controller
    return controller
  }

  function fail(error: unknown, saving = false) {
    const problem = checkInProblem(error, saving)
    setStage({ kind: 'problem', problem })
    if (problem.access) accessLost.current?.(problem.access)
  }

  async function review(tripId: string, ticketCode: string) {
    const controller = begin()
    setActiveTrip(tripId)
    setStage({ kind: 'busy', message: 'Đang kiểm tra điều kiện check-in của vé…' })
    try {
      const facts = await checkEligibility(tripId, ticketCode, controller.signal)
      if (!controller.signal.aborted) setStage({ kind: 'review', facts })
    } catch (error) {
      if (!isAbortError(error) && !controller.signal.aborted) fail(error)
    }
  }

  async function listTickets(tripId: string, reference: string) {
    const controller = begin()
    setActiveTrip(tripId)
    setStage({ kind: 'busy', message: 'Đang tải danh sách vé của Booking…' })
    try {
      const data = await getBookingTickets(tripId, reference, controller.signal)
      if (!controller.signal.aborted) setStage({ kind: 'tickets', data })
    } catch (error) {
      if (!isAbortError(error) && !controller.signal.aborted) fail(error)
    }
  }

  // S02 handoff: run C01 once for the handed-over Ticket (the busy state was set as initial state).
  useEffect(() => {
    if (!handoffTrip || !handoffTicket) return
    const controller = new AbortController()
    request.current = controller
    checkEligibility(handoffTrip, handoffTicket, controller.signal)
      .then(facts => { if (!controller.signal.aborted) setStage({ kind: 'review', facts }) })
      .catch(error => {
        if (isAbortError(error) || controller.signal.aborted) return
        const problem = checkInProblem(error)
        setStage({ kind: 'problem', problem })
        if (problem.access) accessLost.current?.(problem.access)
      })
    return () => controller.abort()
  }, [handoffTrip, handoffTicket])

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const next = { trip: validateTripId(selectedTrip) ?? undefined, code: validateCode(code) ?? undefined }
    setErrors(next)
    if (next.trip || next.code) return
    if (codeKind === 'bookingReference') void listTickets(selectedTrip, code)
    else void review(selectedTrip, code)
  }

  async function confirm(facts: Eligibility) {
    const controller = begin()
    setStage({ kind: 'saving', facts })
    try {
      const result = await confirmCheckIn(facts.tripId, facts.ticketCode, facts.boardingStopId, controller.signal)
      if (!controller.signal.aborted) setStage({ kind: 'done', result, facts })
    } catch (error) {
      if (!isAbortError(error) && !controller.signal.aborted) fail(error, true)
    }
  }

  function decline(facts: Eligibility) {
    request.current?.abort()
    setStage({ kind: 'declined', ticketCode: facts.ticketCode })
  }

  function next() {
    request.current?.abort()
    setCode('')
    setErrors({})
    setStage({ kind: 'idle' })
    document.getElementById('s03-code')?.focus()
  }

  const busy = stage.kind === 'busy' || stage.kind === 'saving'
  const tripLabel = (trip: UpcomingItem) =>
    `${formatDateTime(trip.firstStopDepartureTime)} · ${trip.route.routeName} · ${tripLabels[trip.status].text}`

  return <div className="detail-grid staff-ci-checkin">
    <div className="detail-main">
      <form className="panel staff-ci-form" onSubmit={submit} noValidate aria-labelledby="s03-form-title">
        <div className="panel-heading">
          <h2 id="s03-form-title">Soát vé theo chuyến</h2>
          <span className="panel-tag">Bước 1–2</span>
        </div>
        <div className="field staff-ci-field">
          <label htmlFor="s03-trip">1. Chuyến đang đón khách</label>
          <div className="select-wrap">
            <select id="s03-trip" value={tripChoice} aria-invalid={errors.trip && tripChoice !== MANUAL ? true : undefined}
              onChange={event => { setTripChoice(event.target.value); setStage({ kind: 'idle' }) }}>
              <option value="" disabled>{trips.length ? 'Chọn chuyến hôm nay hoặc ngày mai' : 'Chưa có chuyến gợi ý, nhập mã chuyến'}</option>
              {trips.map(trip => <option key={trip.tripId} value={trip.tripId}>{tripLabel(trip)}</option>)}
              <option value={MANUAL}>Nhập mã chuyến (UUID)…</option>
            </select>
          </div>
          {(tripChoice === MANUAL || (!trips.length && tripChoice === '')) && <>
            <label htmlFor="s03-trip-id" className="staff-ci-sublabel">Mã chuyến (UUID)</label>
            <input id="s03-trip-id" type="text" autoComplete="off" spellCheck={false} value={manualTrip}
              placeholder="21000000-0000-4000-8000-000000000501"
              aria-invalid={errors.trip ? true : undefined} aria-describedby={errors.trip ? 's03-trip-error' : undefined}
              onChange={event => { setManualTrip(event.target.value); setTripChoice(MANUAL); setStage({ kind: 'idle' }) }} />
          </>}
          {errors.trip && <p id="s03-trip-error" className="field-error" role="alert">{errors.trip}</p>}
        </div>
        <fieldset className="staff-ci-kinds">
          <legend>2. Hành khách đưa</legend>
          {([['ticketCode', 'Mã vé'], ['bookingReference', 'Mã đặt chỗ (chọn từng vé)']] as const).map(([id, label]) =>
            <label key={id} className="staff-ci-kind" data-active={codeKind === id}>
              <input type="radio" name="s03-kind" value={id} checked={codeKind === id}
                onChange={() => { setCodeKind(id); setStage({ kind: 'idle' }) }} />
              <span>{label}</span>
            </label>)}
        </fieldset>
        <div className="staff-ci-search-row">
          <div className="field staff-ci-field">
            <label htmlFor="s03-code">{codeKind === 'ticketCode' ? 'Nhập mã vé' : 'Nhập mã đặt chỗ'}</label>
            <input id="s03-code" type="text" autoComplete="off" spellCheck={false} value={code}
              placeholder={codeKind === 'ticketCode' ? 'TK-…' : 'BK-…'}
              aria-invalid={errors.code ? true : undefined} aria-describedby={errors.code ? 's03-code-error' : undefined}
              onChange={event => setCode(event.target.value)} />
            {errors.code && <p id="s03-code-error" className="field-error" role="alert">{errors.code}</p>}
          </div>
          <div className="staff-ci-actions">
            <button type="submit" className="primary-button" disabled={busy}>
              <JourneyIcon name="search" /><span>{codeKind === 'ticketCode' ? 'Kiểm tra vé' : 'Xem vé của Booking'}</span>
            </button>
          </div>
        </div>
        <p className="staff-ci-hint">Kiểm tra vé không ghi nhận check-in. Chỉ khi Staff bấm “Xác nhận check-in” hệ thống mới kiểm tra lại và lưu.</p>
      </form>

      {stage.kind === 'tickets' && <section className="panel" aria-labelledby="s03-tickets-title">
        <div className="panel-heading">
          <h2 id="s03-tickets-title">Vé của Booking <span className="inline-code">{stage.data.bookingReference}</span></h2>
          <span className="panel-tag">{stage.data.tickets.length} vé</span>
        </div>
        <p className="staff-ci-hint">Chọn đúng vé của hành khách đang lên xe. Chọn Booking không check-in cả Booking.</p>
        {stage.data.tickets.length === 0
          ? <p className="read-only-note">Booking này chưa có vé trên chuyến đã chọn.</p>
          : <ul className="staff-ci-ticket-list">{stage.data.tickets.map(ticket => <li key={ticket.ticketCode}>
            <div><span className="inline-code">{ticket.ticketCode}</span><strong>{ticket.travellerName}</strong>
              <span className="staff-ci-num">Ghế {ticket.seatCode}</span></div>
            <StatusChip label={ticketLabels[ticket.ticketStatus]} />
            <button type="button" className="outline-button staff-ci-small" disabled={busy}
              onClick={() => void review(stage.data.tripId, ticket.ticketCode)}
              aria-label={`Kiểm tra vé ${ticket.ticketCode}`}>Kiểm tra vé</button>
          </li>)}</ul>}
      </section>}
    </div>

    <aside className="panel staff-ci-review" aria-live="polite">
      {stage.kind === 'idle' && <div className="staff-ci-state staff-ci-placeholder">
        <JourneyIcon name="steering" />
        <p>Chọn chuyến và nhập mã vé để xem thông tin hành khách trước khi check-in.</p>
      </div>}
      {stage.kind === 'busy' && <div className="staff-ci-state" role="status">
        <span className="loading-indicator" aria-hidden="true"><span /><span /><span /></span><p>{stage.message}</p>
      </div>}
      {stage.kind === 'problem' && <Notice problem={stage.problem} />}
      {stage.kind === 'tickets' && <div className="staff-ci-state staff-ci-placeholder">
        <JourneyIcon name="seat" />
        <p>Chọn đúng vé của hành khách đang lên xe trong danh sách để kiểm tra điều kiện.</p>
      </div>}
      {stage.kind === 'declined' && <div className="staff-ci-notice" data-tone="info" role="status">
        <JourneyIcon name="info" />
        <div><h3>Chưa check-in</h3><p>Đã bỏ qua vé <span className="inline-code">{stage.ticketCode}</span>. Vé giữ nguyên trạng thái.</p></div>
      </div>}
      {(stage.kind === 'review' || stage.kind === 'saving') && <ReviewCard facts={stage.facts}
        headingRef={reviewHeading} saving={stage.kind === 'saving'}
        onConfirm={() => void confirm(stage.facts)} onDecline={() => decline(stage.facts)} />}
      {stage.kind === 'done' && <div className="staff-ci-done">
        <div className="staff-ci-notice" data-tone="success" role="status">
          <JourneyIcon name="check" />
          <div><h3 ref={reviewHeading} tabIndex={-1}>Đã check-in</h3>
            <p>Vé <span className="inline-code">{stage.result.ticketCode}</span> của {stage.facts.travellerName} (ghế {stage.facts.seatCode})
              đã check-in lúc <span className="staff-ci-num">{formatTime(stage.result.checkedInAt)}</span>. Các vé khác của Booking giữ nguyên trạng thái.</p></div>
        </div>
        <button type="button" className="primary-button full-button" onClick={next}>
          <JourneyIcon name="refresh" /><span>Soát vé tiếp theo</span>
        </button>
      </div>}
      {activeTrip && stage.kind !== 'idle' && <p className="staff-ci-hint">Chuyến đang soát: <span className="inline-code">{activeTrip}</span></p>}
    </aside>
  </div>
}

function ReviewCard({ facts, saving, headingRef, onConfirm, onDecline }: {
  facts: Eligibility
  saving: boolean
  headingRef: RefObject<HTMLHeadingElement | null>
  onConfirm: () => void
  onDecline: () => void
}) {
  return <div className="staff-ci-review-card">
    <p className="section-kicker">Bước 3 · Kiểm tra trước khi xác nhận</p>
    <h2 ref={headingRef} tabIndex={-1}>{facts.travellerName}</h2>
    <div className="staff-ci-eligible"><JourneyIcon name="check" /><span>Đủ điều kiện check-in</span></div>
    <div className="staff-ci-seat"><small>Ghế</small><strong>{facts.seatCode}</strong></div>
    <dl className="staff-ci-facts staff-ci-facts-single">
      <div><dt>Điểm lên (đối chiếu với hành khách)</dt><dd><strong>{facts.boardingStopName}</strong></dd></div>
      <div><dt>Điểm xuống</dt><dd>{facts.alightingStopName}</dd></div>
      <div><dt>Giờ lên dự kiến (giờ VN)</dt><dd className="staff-ci-num">{formatDateTime(facts.plannedBoardingTime)}</dd></div>
      <div><dt>Mã vé</dt><dd><span className="inline-code">{facts.ticketCode}</span> <StatusChip label={ticketLabels[facts.ticketStatus]} /></dd></div>
      <div><dt>Mã đặt chỗ</dt><dd><span className="inline-code">{facts.bookingReference}</span></dd></div>
      <div><dt>Chuyến</dt><dd><StatusChip label={tripLabels[facts.tripStatus]} /></dd></div>
    </dl>
    <p className="staff-ci-hint">Chỉ xác nhận khi hành khách đang lên xe đúng tại <strong>{facts.boardingStopName}</strong>.</p>
    <div className="staff-ci-confirm">
      <button type="button" className="sk-action sk-action-dark staff-ci-confirm-button" onClick={onConfirm} disabled={saving}>
        <span>{saving ? 'Đang lưu check-in…' : 'Xác nhận check-in'}</span>
        <span className="sk-action-icon" aria-hidden="true"><JourneyIcon name="check" /></span>
      </button>
      <button type="button" className="outline-button full-button" onClick={onDecline} disabled={saving}>
        <JourneyIcon name="close" /><span>Không xác nhận</span>
      </button>
    </div>
  </div>
}
