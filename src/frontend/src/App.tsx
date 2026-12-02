import { useEffect, useRef, useState } from 'react'
import { LoginForm } from './features/identity/LoginForm'
import { DetailsPage, HomePage, ResultsPage, SeatsPage } from './features/journey/JourneyPages'
import { JourneyIcon } from './features/journey/JourneyIcon'
import { useJourneyState } from './features/journey/useJourneyState'
import { restoreSession, type AccountRole, type AccountSession } from './shared/api/identity'
import './features/journey/journey.css'

const roleLabels: Record<AccountRole, string> = {
  PASSENGER: 'Hành khách',
  STAFF: 'Nhân viên',
  ADMINISTRATOR: 'Quản trị viên',
}

function App() {
  const journey = useJourneyState()
  const [account, setAccount] = useState<AccountSession | null>()
  const [loginOpen, setLoginOpen] = useState(false)
  const main = useRef<HTMLElement>(null)
  useEffect(() => { main.current?.focus() }, [journey.page, loginOpen])
  useEffect(() => {
    const controller = new AbortController()
    void restoreSession(controller.signal).then(session => {
      if (!controller.signal.aborted) setAccount(session)
    }).catch(() => {
      if (!controller.signal.aborted) setAccount(null)
    })
    return () => controller.abort()
  }, [])

  function openHome() {
    setLoginOpen(false)
    journey.navigate('home')
  }

  const selected = journey.detail.data?.selectedSegment
  return <div className="app-shell"><a className="skip-link" href="#main-content">Đến nội dung chính</a>
    <header className="topbar">
      <a className="brand" href="#home" onClick={e => { e.preventDefault(); openHome() }}><span className="brand-mark"><JourneyIcon name="bus"/></span><span><b>BusTrip</b><small>Hành trình của bạn</small></span></a>
      <nav className="main-nav" aria-label="Điều hướng chính"><button className={loginOpen ? undefined : 'nav-active'} onClick={openHome}>Tìm chuyến</button></nav>
      {account && <span className="role-label">{account.fullName} · {roleLabels[account.role]}</span>}
      {account === null && !loginOpen && <button className="outline-button login-trigger" onClick={() => setLoginOpen(true)}>Đăng nhập</button>}
    </header>
    <main id="main-content" ref={main} tabIndex={-1}>
      {loginOpen ? <LoginForm onLogin={session => { setAccount(session); setLoginOpen(false) }} /> : <>
        {journey.page === 'home' && <HomePage criteria={journey.draftCriteria} setCriteria={journey.setDraftCriteria} catalogue={journey.catalogue} onSubmit={journey.submitSearch} onRetry={() => journey.retry('catalogue')}/>}
        {journey.page === 'results' && journey.submittedCriteria && <ResultsPage criteria={journey.submittedCriteria} state={journey.search} onNavigate={journey.navigate} onSelectTrip={journey.selectTrip} onPage={journey.changeSearchPage} onRetry={() => journey.retry('search')}/>}
        {journey.page === 'details' && <DetailsPage state={journey.detail} onNavigate={journey.navigate} onRetry={() => journey.retry('detail')} onOpenSeats={journey.openSeats}/>}
        {journey.page === 'seats' && journey.selectedTrip && selected && <SeatsPage selection={{ tripId: journey.selectedTrip.tripId, fromStopId: selected.fromStopId, toStopId: selected.toStopId }} onNavigate={journey.navigate}/>}
      </>}
    </main>
    <footer className="footer"><a className="brand footer-brand" href="#home" onClick={e => { e.preventDefault(); openHome() }}><span className="brand-mark"><JourneyIcon name="bus"/></span><b>BusTrip</b></a><span>Tra cứu chuyến · Chi tiết · Tình trạng ghế</span><span>Chỉ tra cứu · Không đặt vé hoặc giữ chỗ</span></footer>
  </div>
}
export default App
