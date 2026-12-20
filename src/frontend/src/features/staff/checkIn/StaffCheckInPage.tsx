import { UpcomingDeparturesPage } from '../upcomingDepartures/UpcomingDeparturesPage'
import type { UpcomingItem } from '../upcomingDepartures/upcomingDeparturesApi'
import { useState } from 'react'
import { JourneyIcon } from '../../journey/JourneyIcon'
import { useSession } from '../../../shared/session/sessionContext'
import { StaffCheckInPanel, type CheckInHandoff } from './StaffCheckInPanel'
import { StaffLookupPanel } from './StaffLookupPanel'
import './staffCheckIn.css'

type Tab = 'lookup' | 'checkin'

export type StaffCheckInPageProps = {
  /** Trip chosen in S01 "Chuyến sắp khởi hành"; opens the check-in tab for that Trip. */
  initialTripId?: string | null
  initialTrip?: UpcomingItem
  directCheckIn?: boolean
  onAccessLost?: (status: 401 | 403) => void
}

/**
 * Route `#staff-checkin`: UC-S02 Look Up Booking and UC-S03 Check In Passenger (with UC-C01).
 * All lookup data lives in this component's state, so it is cleared when Staff leaves the screen or the
 * session ends and the route guard unmounts it (BR-S02-03).
 */
export function StaffCheckInPage({ initialTripId = null, initialTrip, directCheckIn = false, onAccessLost }: StaffCheckInPageProps) {
  const session = useSession()
  // The route also admits ADMINISTRATOR, but S02/S03 APIs accept only ROLE_STAFF (contract 3.1/3.4).
  const isStaff = session.hasRole('STAFF')
  const [tab, setTab] = useState<Tab>(initialTripId || directCheckIn ? 'checkin' : 'lookup')
  const [pickerRevision, setPickerRevision] = useState(0)
  const [lookupRevision, setLookupRevision] = useState(0)
  const [handoff, setHandoff] = useState<CheckInHandoff | null>(
    initialTripId ? { tripId: initialTripId, nonce: 0 } : null)

  function checkInFromLookup(tripId: string, ticketCode: string) {
    setHandoff(previous => ({ tripId, ticketCode, nonce: (previous?.nonce ?? 0) + 1 }))
    setPickerRevision(value => value + 1)
    setTab('checkin')
  }

  const tabs: { id: Tab; label: string; icon: 'search' | 'check' }[] = [
    { id: 'lookup', label: 'Tra cứu Booking / vé', icon: 'search' },
    { id: 'checkin', label: 'Soát vé & check-in', icon: 'check' },
  ]

  return <section className="page-section wrap page-enter staff-ci" aria-labelledby="staff-ci-title">
    <header className="results-heading staff-ci-heading">
      <div>
        <p className="section-kicker">Vận hành tại bến</p>
        <h1 id="staff-ci-title">Soát vé & check-in hành khách</h1>
        <p className="page-subtitle">Đối chiếu vé trước khi hành khách lên xe. Hệ thống chỉ ghi nhận check-in khi bạn bấm xác nhận.</p>
      </div>
      <span className="staff-ci-zone"><JourneyIcon name="clock" /><span>Giờ Việt Nam (UTC+7)</span></span>
    </header>

    {!isStaff && <div className="staff-ci-notice" data-tone="warning" role="alert">
      <JourneyIcon name="alert" />
      <div><h3>Cần tài khoản Staff</h3>
        <p>Tra cứu Booking/vé và check-in chỉ dành cho tài khoản Staff. Tài khoản quản trị không thực hiện được thao tác này; hãy đăng nhập bằng tài khoản Staff.</p></div>
    </div>}

    {isStaff && <>
    <div className="staff-ci-tabs" role="tablist" aria-label="Chức năng soát vé">
      {tabs.map(item => <button key={item.id} type="button" role="tab" id={`staff-ci-tab-${item.id}`}
        aria-selected={tab === item.id} aria-controls={`staff-ci-panel-${item.id}`} tabIndex={tab === item.id ? 0 : -1}
        className="staff-ci-tab" onClick={() => setTab(item.id)}
        onKeyDown={event => {
          if (event.key !== 'ArrowRight' && event.key !== 'ArrowLeft') return
          const next = tab === 'lookup' ? 'checkin' : 'lookup'
          setTab(next)
          document.getElementById(`staff-ci-tab-${next}`)?.focus()
        }}>
        <JourneyIcon name={item.icon} /><span>{item.label}</span>
      </button>)}
    </div>

    {/* Both panels stay mounted so switching tabs keeps the current review; hidden panels are inert. */}
    <div role="tabpanel" id="staff-ci-panel-lookup" aria-labelledby="staff-ci-tab-lookup" hidden={tab !== 'lookup'}>
      <StaffLookupPanel key={lookupRevision} onCheckInTicket={checkInFromLookup} onAccessLost={onAccessLost} />
    </div>
    <div role="tabpanel" id="staff-ci-panel-checkin" aria-labelledby="staff-ci-tab-checkin" hidden={tab !== 'checkin'}>
      <UpcomingDeparturesPage key={`picker-${pickerRevision}`} picker initialTrip={pickerRevision ? undefined : initialTrip} initialTripId={handoff?.tripId} onAccessLost={onAccessLost} onClearTrip={() => { setHandoff(null); setLookupRevision(value => value + 1) }} onPickTrip={trip => { setHandoff(previous => ({ tripId: trip.tripId, nonce: (previous?.nonce ?? 0) + 1 })); setLookupRevision(value => value + 1) }} />
      <StaffCheckInPanel key={`checkin-${handoff?.nonce ?? 'none'}`} handoff={handoff} onAccessLost={onAccessLost} />
    </div>
    </>}
  </section>
}
