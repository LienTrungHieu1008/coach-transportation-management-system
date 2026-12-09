import { useEffect, useRef, useState, type FormEvent } from 'react'
import { DetailsPage, HomePage, ResultsPage, SeatsPage } from './features/journey/JourneyPages'
import { JourneyIcon } from './features/journey/JourneyIcon'
import { useJourneyState } from './features/journey/useJourneyState'
import './features/journey/journey.css'

function App() {
  const journey = useJourneyState()
  const main = useRef<HTMLElement>(null)
  const [guideOpen, setGuideOpen] = useState(false)
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false)
  const [quickQuery, setQuickQuery] = useState('')

  useEffect(() => {
    main.current?.focus()
  }, [journey.page])

  useEffect(() => {
    if (!guideOpen && !mobileMenuOpen) return
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setGuideOpen(false)
        setMobileMenuOpen(false)
      }
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [guideOpen, mobileMenuOpen])

  function scrollToSection(sectionId: string, focusId?: string) {
    setMobileMenuOpen(false)
    if (journey.page !== 'home') {
      journey.navigate('home')
    }
    window.requestAnimationFrame(() => {
      if (sectionId === 'top') {
        window.scrollTo({ top: 0, behavior: 'smooth' })
        return
      }
      const section = document.getElementById(sectionId)
      section?.scrollIntoView({ behavior: 'smooth', block: 'start' })
      if (focusId) {
        const target = document.getElementById(focusId)
        target?.focus()
      }
    })
  }

  function handleQuickSearch(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const term = quickQuery.trim().toLowerCase()
    if (term && journey.catalogue.data?.length) {
      const matched = journey.catalogue.data.find(s => s.name.toLowerCase().includes(term))
      if (matched) {
        journey.setDraftCriteria({ ...journey.draftCriteria, fromStopId: matched.id })
      }
    }
    scrollToSection('search-trip', 'from-stop')
  }

  const selected = journey.detail.data?.selectedSegment

  return (
    <div className="app-shell">
      <a className="skip-link" href="#main-content">Đến nội dung chính</a>

      {/* Skilens Floating Glass Nav Wrapper */}
      <header className="sk-nav-wrapper">
        <div className="sk-nav-inner">
          {/* Left Floating Brand & Quick Search Capsule */}
          <div className="sk-brand-dock">
            <a
              className="brand"
              href="#home-top"
              onClick={e => {
                e.preventDefault()
                scrollToSection('top')
              }}
            >
              <span className="brand-mark" aria-hidden="true">
                <JourneyIcon name="bus" />
              </span>
              <span className="brand-copy">
                <b>BusTrip</b>
                <small>Hành trình của bạn</small>
              </span>
            </a>

            <form className="header-search" role="search" aria-label="Tìm kiếm chuyến đi" onSubmit={handleQuickSearch}>
              <span className="header-search-icon" aria-hidden="true">
                <JourneyIcon name="search" />
              </span>
              <input
                type="search"
                className="header-search-input"
                value={quickQuery}
                onChange={e => setQuickQuery(e.target.value)}
                placeholder="Tìm kiếm chuyến đi"
                aria-label="Tìm kiếm chuyến đi"
              />
            </form>
          </div>

          {/* Right Skilens Floating Glass Navigation Pill */}
          <nav className={`sk-nav-pill ${mobileMenuOpen ? 'is-open' : ''}`} aria-label="Điều hướng chính">
            <div className="sk-nav-links">
              <a
                className="sk-nav-link"
                href="#about"
                onClick={e => {
                  e.preventDefault()
                  scrollToSection('about')
                }}
              >
                Giới thiệu
              </a>
              <a
                className="sk-nav-link"
                href="#work"
                onClick={e => {
                  e.preventDefault()
                  scrollToSection('work')
                }}
              >
                Tuyến nổi bật
              </a>
              <a
                className="sk-nav-link"
                href="#services"
                onClick={e => {
                  e.preventDefault()
                  scrollToSection('services')
                }}
              >
                Dịch vụ
              </a>
              <a
                className="sk-nav-link"
                href="#faq"
                onClick={e => {
                  e.preventDefault()
                  scrollToSection('faq')
                }}
              >
                Hỏi đáp
              </a>
            </div>

            <button
              type="button"
              className="sk-action sk-action-light sk-nav-cta"
              onClick={() => scrollToSection('search-trip', 'from-stop')}
            >
              <span>Tìm chuyến ngay</span>
              <span className="sk-action-icon" aria-hidden="true">
                <JourneyIcon name="arrowUpRight" className="btn-arrow-diag" />
              </span>
            </button>

            <button
              type="button"
              className="sk-menu-toggle"
              aria-label={mobileMenuOpen ? 'Đóng menu điều hướng' : 'Mở menu điều hướng'}
              aria-expanded={mobileMenuOpen}
              onClick={() => setMobileMenuOpen(open => !open)}
            >
              <JourneyIcon name={mobileMenuOpen ? 'close' : 'menu'} />
            </button>
          </nav>
        </div>
      </header>

      <main id="main-content" ref={main} tabIndex={-1} className={journey.page === 'home' ? 'main-home' : 'main-inner'}>
        {journey.page === 'home' && (
          <HomePage
            criteria={journey.draftCriteria}
            setCriteria={journey.setDraftCriteria}
            catalogue={journey.catalogue}
            onSubmit={journey.submitSearch}
            onRetry={() => journey.retry('catalogue')}
            onOpenGuide={() => setGuideOpen(true)}
          />
        )}
        {journey.page === 'results' && journey.submittedCriteria && (
          <ResultsPage
            criteria={journey.submittedCriteria}
            state={journey.search}
            onNavigate={journey.navigate}
            onSelectTrip={journey.selectTrip}
            onPage={journey.changeSearchPage}
            onRetry={() => journey.retry('search')}
          />
        )}
        {journey.page === 'details' && (
          <DetailsPage
            state={journey.detail}
            onNavigate={journey.navigate}
            onRetry={() => journey.retry('detail')}
            onOpenSeats={journey.openSeats}
          />
        )}
        {journey.page === 'seats' && journey.selectedTrip && selected && (
          <SeatsPage
            selection={{
              tripId: journey.selectedTrip.tripId,
              fromStopId: selected.fromStopId,
              toStopId: selected.toStopId,
            }}
            onNavigate={journey.navigate}
          />
        )}
      </main>

      {/* Skilens Dark Slate Footer */}
      <footer className="sk-footer">
        <div className="sk-footer-inner wrap">
          <div className="sk-footer-top">
            <h2 className="sk-footer-statement">
              Lên xe. Khởi hành. Khám phá mọi cung đường cùng BusTrip!
            </h2>
            <button
              type="button"
              className="sk-action sk-action-light"
              onClick={() => scrollToSection('search-trip', 'from-stop')}
            >
              <span>Tìm chuyến ngay</span>
              <span className="sk-action-icon" aria-hidden="true">
                <JourneyIcon name="arrowUpRight" className="btn-arrow-diag" />
              </span>
            </button>
          </div>

          <div className="sk-footer-mid">
            <div className="sk-footer-meta-item">
              <small>Múi giờ chuẩn</small>
              <span>Việt Nam · UTC+7</span>
            </div>
            <div className="sk-footer-meta-item">
              <small>Chế độ truy cập</small>
              <span>Tra cứu công khai · Không giữ chỗ</span>
            </div>
            <div className="sk-footer-meta-item">
              <small>Điều hướng nhanh</small>
              <div className="sk-footer-inline-links">
                <a href="#about" onClick={e => { e.preventDefault(); scrollToSection('about') }}>Giới thiệu</a>
                <a href="#work" onClick={e => { e.preventDefault(); scrollToSection('work') }}>Tuyến nổi bật</a>
                <a href="#services" onClick={e => { e.preventDefault(); scrollToSection('services') }}>Dịch vụ</a>
                <a href="#faq" onClick={e => { e.preventDefault(); scrollToSection('faq') }}>Hỏi đáp</a>
              </div>
            </div>
            <div className="sk-footer-meta-item">
              <small>Hỗ trợ hành khách</small>
              <button
                type="button"
                className="sk-footer-link-btn"
                onClick={() => setGuideOpen(true)}
              >
                Hướng dẫn tra cứu công khai
              </button>
            </div>
          </div>

          <div className="sk-footer-bottom">
            <a
              className="brand footer-brand"
              href="#home-top"
              onClick={e => {
                e.preventDefault()
                scrollToSection('top')
              }}
            >
              <span className="brand-mark" aria-hidden="true">
                <JourneyIcon name="bus" />
              </span>
              <span className="brand-copy">
                <b>BusTrip</b>
                <small>Hành trình của bạn</small>
              </span>
            </a>
            <span className="sk-footer-copy">© 2026 BusTrip. Bảo lưu mọi quyền.</span>
          </div>
        </div>
      </footer>

      {guideOpen && (
        <div
          className="modal-backdrop"
          role="presentation"
          onClick={e => {
            if (e.target === e.currentTarget) setGuideOpen(false)
          }}
        >
          <div
            className="modal-card"
            role="dialog"
            aria-modal="true"
            aria-labelledby="guide-modal-title"
          >
            <div className="modal-header">
              <div className="modal-title-group">
                <span className="modal-icon" aria-hidden="true">
                  <JourneyIcon name="info" />
                </span>
                <div>
                  <p className="section-kicker">Thông báo hệ thống</p>
                  <h2 id="guide-modal-title">Hướng dẫn tra cứu công khai</h2>
                </div>
              </div>
              <button
                type="button"
                className="modal-close"
                aria-label="Đóng hộp thoại"
                onClick={() => setGuideOpen(false)}
              >
                <JourneyIcon name="close" />
              </button>
            </div>
            <ul className="modal-list">
              <li>
                <span className="modal-bullet" aria-hidden="true"><JourneyIcon name="check" /></span>
                <span>Chọn <strong>Tìm chuyến ngay</strong> để bắt đầu tìm chuyến.</span>
              </li>
              <li>
                <span className="modal-bullet" aria-hidden="true"><JourneyIcon name="check" /></span>
                <span>Chọn điểm đón, điểm trả và ngày lên xe phù hợp với nhu cầu của bạn.</span>
              </li>
              <li>
                <span className="modal-bullet" aria-hidden="true"><JourneyIcon name="check" /></span>
                <span>Mọi mốc giờ khởi hành, điểm dừng và đóng bán đều hiển thị theo giờ Việt Nam.</span>
              </li>
            </ul>
            <div className="modal-actions">
              <button type="button" className="sk-action sk-action-dark" onClick={() => setGuideOpen(false)}>
                <span>Đã hiểu</span>
                <span className="sk-action-icon" aria-hidden="true">
                  <JourneyIcon name="check" />
                </span>
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  )
}

export default App
