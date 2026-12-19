import { useEffect, useRef, useState, type FormEvent, type ReactNode, type RefObject } from 'react'
import { JourneyIcon } from '../../journey/JourneyIcon'
import { isAbortError } from '../../../shared/api/httpClient'
import { lookupBookings, validateLookup, type LookupItem, type LookupKind, type LookupResponse } from './staffCheckInApi'
import { bookingLabels, formatDateTime, lookupProblem, paymentLabel, ticketLabels, type Problem } from './staffCheckInLabels'
import { StatusChip } from './StatusChip'

type View =
  | { kind: 'idle' }
  | { kind: 'loading' }
  | { kind: 'ready'; data: LookupResponse; query: string }
  | { kind: 'problem'; problem: Problem }

const kinds: { id: LookupKind; label: string; input: string; placeholder: string; hint: string }[] = [
  { id: 'bookingReference', label: 'Mã đặt chỗ', input: 'Nhập mã đặt chỗ', placeholder: 'Ví dụ: BK-0AB18044696F…', hint: 'Mã in trên xác nhận đặt chỗ, bắt đầu bằng BK-. Không phân biệt chữ hoa, chữ thường.' },
  { id: 'ticketCode', label: 'Mã vé', input: 'Nhập mã vé', placeholder: 'Ví dụ: TK-1B5EF99AA9B2…', hint: 'Mã in trên vé, bắt đầu bằng TK-. Không phân biệt chữ hoa, chữ thường.' },
  { id: 'contactPhone', label: 'SĐT liên hệ', input: 'Nhập SĐT liên hệ', placeholder: 'Ví dụ: 0901 234 567', hint: 'Có thể nhập kèm dấu cách, dấu chấm hoặc gạch nối.' },
]

export type StaffLookupPanelProps = {
  /** Hands one Ticket over to S03; lookup itself never checks a passenger in (BR-S02-04). */
  onCheckInTicket: (tripId: string, ticketCode: string) => void
  onAccessLost?: (status: 401 | 403) => void
}

/** UC-S02 Look Up Booking: one key, explicit selection among matches, read-only details. */
export function StaffLookupPanel({ onCheckInTicket, onAccessLost }: StaffLookupPanelProps) {
  const [kind, setKind] = useState<LookupKind>('bookingReference')
  const [value, setValue] = useState('')
  const [formError, setFormError] = useState<string | null>(null)
  const [view, setView] = useState<View>({ kind: 'idle' })
  const [selectedId, setSelectedId] = useState<string | null>(null)
  const request = useRef<AbortController | null>(null)
  const detailHeading = useRef<HTMLHeadingElement>(null)

  useEffect(() => () => request.current?.abort(), [])
  useEffect(() => { if (selectedId) detailHeading.current?.focus() }, [selectedId])

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const invalid = validateLookup(kind, value)
    if (invalid) { setFormError(invalid); return }
    setFormError(null)
    setSelectedId(null)
    request.current?.abort()
    const controller = new AbortController()
    request.current = controller
    setView({ kind: 'loading' })
    try {
      const data = await lookupBookings(kind, value, controller.signal)
      if (controller.signal.aborted) return
      setView({ kind: 'ready', data, query: value.trim() })
      // A single match opens directly; several matches always wait for Staff to choose (BR-S02-01).
      if (data.items.length === 1) setSelectedId(data.items[0].bookingId)
    } catch (error) {
      if (isAbortError(error) || controller.signal.aborted) return
      const problem = lookupProblem(error)
      setView({ kind: 'problem', problem })
      if (problem.access) onAccessLost?.(problem.access)
    }
  }

  function clear() {
    request.current?.abort()
    setValue('')
    setFormError(null)
    setSelectedId(null)
    setView({ kind: 'idle' })
  }

  const active = kinds.find(option => option.id === kind) ?? kinds[0]
  const items = view.kind === 'ready' ? view.data.items : []
  const selected = items.find(item => item.bookingId === selectedId) ?? null

  return <div className="staff-ci-stack">
    <form className="panel staff-ci-form" onSubmit={submit} noValidate aria-labelledby="s02-form-title">
      <div className="panel-heading">
        <h2 id="s02-form-title">Tra cứu Booking / vé</h2>
        <span className="panel-tag">Chỉ xem · không check-in</span>
      </div>
      <fieldset className="staff-ci-kinds">
        <legend>Tra cứu theo</legend>
        {kinds.map(option => <label key={option.id} className="staff-ci-kind" data-active={kind === option.id}>
          <input type="radio" name="s02-kind" value={option.id} checked={kind === option.id}
            onChange={() => { setKind(option.id); setFormError(null) }} />
          <span>{option.label}</span>
        </label>)}
      </fieldset>
      <div className="staff-ci-search-row">
        <div className="field staff-ci-field">
          <label htmlFor="s02-value">{active.input}</label>
          <input id="s02-value" type="text" inputMode={kind === 'contactPhone' ? 'tel' : 'text'} autoComplete="off"
            placeholder={active.placeholder} value={value} aria-invalid={formError ? true : undefined}
            aria-describedby={formError ? 's02-hint s02-error' : 's02-hint'}
            onChange={event => setValue(event.target.value)} />
          <small id="s02-hint" className="staff-ci-hint">{active.hint}</small>
          {formError && <p id="s02-error" className="field-error" role="alert">{formError}</p>}
        </div>
        <div className="staff-ci-actions">
          <button type="submit" className="primary-button" disabled={view.kind === 'loading'}>
            <JourneyIcon name="search" /><span>Tra cứu</span>
          </button>
          <button type="button" className="outline-button" onClick={clear}>
            <JourneyIcon name="reset" /><span>Xóa</span>
          </button>
        </div>
      </div>
    </form>

    {view.kind === 'loading' && <div className="panel staff-ci-state" role="status">
      <span className="loading-indicator" aria-hidden="true"><span /><span /><span /></span>
      <p>Đang tra cứu Booking/vé…</p>
    </div>}
    {view.kind === 'problem' && <Notice problem={view.problem} />}
    {view.kind === 'ready' && items.length === 0 && <div className="panel staff-ci-state staff-ci-empty" role="status">
      <JourneyIcon name="info" />
      <div><h3>Không tìm thấy Booking phù hợp</h3>
        <p>Không có Booking/vé nào khớp <span className="inline-code">{view.query}</span>. Kiểm tra lại hoặc thử khóa tra cứu khác.</p></div>
    </div>}
    {view.kind === 'ready' && items.length > 0 && <div className="staff-ci-lookup-grid">
      <section className="panel staff-ci-results" aria-labelledby="s02-results-title">
        <div className="panel-heading">
          <h2 id="s02-results-title">Kết quả</h2>
          <span className="results-count-pill">{items.length} Booking</span>
        </div>
        {view.data.truncated && <p className="read-only-note" role="status">
          Có hơn {items.length} Booking khớp. Chỉ hiển thị {items.length} Booking lên xe sớm nhất; hãy tra theo mã đặt chỗ hoặc mã vé để thu hẹp.
        </p>}
        {items.length > 1 && <p className="staff-ci-hint">Có nhiều Booking khớp. Chọn đúng Booking cần xem; hệ thống không tự chọn.</p>}
        <ul className="staff-ci-result-list">
          {items.map(item => <li key={item.bookingId}>
            <button type="button" className="staff-ci-result" aria-pressed={item.bookingId === selectedId}
              onClick={() => setSelectedId(item.bookingId)}>
              <span className="staff-ci-result-top">
                <span className="inline-code">{item.bookingReference}</span>
                <StatusChip label={bookingLabels[item.bookingStatus]} />
              </span>
              <strong>{item.contactName ?? 'Không có tên liên hệ'}</strong>
              <span className="staff-ci-result-meta">
                <JourneyIcon name="clock" /><span className="staff-ci-num">{formatDateTime(item.plannedBoardingTime)}</span>
              </span>
              <span className="staff-ci-result-meta">
                <JourneyIcon name="pin" /><span>{item.boardingStopName}</span><JourneyIcon name="arrowRight" /><span>{item.alightingStopName}</span>
              </span>
              <span className="staff-ci-result-meta"><JourneyIcon name="seat" /><span>{item.tickets.length} vé</span></span>
            </button>
          </li>)}
        </ul>
      </section>
      {selected
        ? <BookingDetail item={selected} headingRef={detailHeading} onCheckInTicket={onCheckInTicket} />
        : <div className="panel staff-ci-state staff-ci-placeholder">
          <JourneyIcon name="arrowLeft" />
          <p>Chọn một Booking trong danh sách để xem hành khách, chặng, ghế và trạng thái.</p>
        </div>}
    </div>}
  </div>
}

function BookingDetail({ item, headingRef, onCheckInTicket }: {
  item: LookupItem
  headingRef: RefObject<HTMLHeadingElement | null>
  onCheckInTicket: (tripId: string, ticketCode: string) => void
}) {
  return <section className="panel staff-ci-detail" aria-labelledby="s02-detail-title">
    <div className="panel-heading">
      <h2 id="s02-detail-title" ref={headingRef} tabIndex={-1}>Booking <span className="inline-code">{item.bookingReference}</span></h2>
    </div>
    <dl className="staff-ci-facts">
      <div><dt>Người liên hệ</dt><dd>{item.contactName ?? 'Không có'}</dd></div>
      <div><dt>SĐT liên hệ</dt><dd className="staff-ci-num">{item.contactPhone ?? 'Không có'}</dd></div>
      <div><dt>Giờ lên xe (giờ VN)</dt><dd className="staff-ci-num">{formatDateTime(item.plannedBoardingTime)}</dd></div>
      <div><dt>Điểm lên</dt><dd>{item.boardingStopName}</dd></div>
      <div><dt>Điểm xuống</dt><dd>{item.alightingStopName}</dd></div>
      <div><dt>Trạng thái Booking</dt><dd><StatusChip label={bookingLabels[item.bookingStatus]} /></dd></div>
      <div><dt>Thanh toán</dt><dd><StatusChip label={paymentLabel(item.paymentStatus)} /></dd></div>
      <div className="staff-ci-facts-wide"><dt>Mã chuyến</dt><dd className="inline-code">{item.tripId}</dd></div>
    </dl>
    <h3 className="staff-ci-subtitle">Vé ({item.tickets.length})</h3>
    {item.tickets.length === 0
      ? <p className="read-only-note">Booking chưa có vé (chưa thanh toán xong hoặc đã hết hạn giữ chỗ).</p>
      : <div className="staff-ci-table-wrap">
        <table className="staff-ci-table">
          <thead><tr><th scope="col">Mã vé</th><th scope="col">Hành khách</th><th scope="col">Ghế</th><th scope="col">Trạng thái</th><th scope="col"><span className="staff-ci-sr">Thao tác</span></th></tr></thead>
          <tbody>{item.tickets.map(ticket => <tr key={ticket.ticketCode}>
            <td><span className="inline-code">{ticket.ticketCode}</span></td>
            <td>{ticket.travellerName}</td>
            <td className="staff-ci-num">{ticket.seatCode}</td>
            <td><StatusChip label={ticketLabels[ticket.ticketStatus]} /></td>
            <td>{ticket.ticketStatus === 'Valid' && item.bookingStatus === 'Confirmed' &&
              <button type="button" className="outline-button staff-ci-small"
                onClick={() => onCheckInTicket(item.tripId, ticket.ticketCode)}
                aria-label={`Soát vé ${ticket.ticketCode} để check-in`}>
                <span>Soát vé</span><JourneyIcon name="arrowRight" />
              </button>}</td>
          </tr>)}</tbody>
        </table>
      </div>}
    <p className="staff-ci-hint">Tra cứu chỉ để xem. Check-in chỉ diễn ra ở bước soát vé, sau khi kiểm tra điều kiện và Staff xác nhận.</p>
  </section>
}

export function Notice({ problem, children }: { problem: Problem; children?: ReactNode }) {
  return <div className="staff-ci-notice" data-tone={problem.tone} role="alert">
    <JourneyIcon name="alert" />
    <div><h3>{problem.title}</h3><p>{problem.detail}</p>{children}</div>
  </div>
}
