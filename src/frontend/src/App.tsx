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
  const [scrolled, setScrolled] = useState(false)
  const [quickQuery, setQuickQuery] = useState('')

  useEffect(() => {
    main.current?.focus()
  }, [journey.page])

  useEffect(() => {
    const onScroll = () => setScrolled(window.scrollY > 24)
    onScroll()
    window.addEventListener('scroll', onScroll, { passive: true })
    return () => window.removeEventListener('scroll', onScroll)
  }, [])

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
  const isHomeOverlay = journey.page === 'home' && !scrolled && !mobileMenuOpen

  return (
    <div className="app-shell">
      <a className="skip-link" href="#main-content">Đến nội dung chính</a>
      <header className={`topbar ${isHomeOverlay ? 'topbar-overlay' : 'topbar-solid'}`}>
        <div className="topbar-inner wrap">
          <a
            className="brand"
            href="#home"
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

          <nav className={`topbar-nav ${mobileMenuOpen ? 'is-open' : ''}`} aria-label="Điều hướng chính">
            <a
              className="nav-link"
              href="#home"
              onClick={e => {
                e.preventDefault()
                scrollToSection('top')
              }}
            >
              Trang chủ
            </a>
            <a
              className="nav-link"
              href="#search-trip"
              onClick={e => {
                e.preventDefault()
                scrollToSection('search-trip', 'from-stop')
              }}
            >
              Tìm chuyến
            </a>
            <a
              className="nav-link"
              href="#stops-directory"
              onClick={e => {
                e.preventDefault()
                scrollToSection('stops-directory')
              }}
            >
              Điểm phục vụ
            </a>
            <a
              className="nav-link"
              href="#process-section"
              onClick={e => {
                e.preventDefault()
                scrollToSection('process-section')
              }}
            >
              Quy trình
            </a>
            <a
              className="nav-link"
              href="#guide"
              onClick={e => {
                e.preventDefault()
                setMobileMenuOpen(false)
                setGuideOpen(true)
              }}
            >
              Hướng dẫn
            </a>
          </nav>

          <div className="topbar-actions">
            <button
              type="button"
              className="primary-button topbar-cta"
              onClick={() => scrollToSection('search-trip', 'from-stop')}
            >
              <span>Tra cứu ngay</span>
              <span className="arrow-wrap" aria-hidden="true">
                <JourneyIcon name="arrowUpRight" className="btn-arrow-diag" />
              </span>
            </button>
            <button
              type="button"
              className="menu-toggle"
              aria-label={mobileMenuOpen ? 'Đóng menu điều hướng' : 'Mở menu điều hướng'}
              aria-expanded={mobileMenuOpen}
              onClick={() => setMobileMenuOpen(open => !open)}
            >
              <JourneyIcon name={mobileMenuOpen ? 'close' : 'menu'} />
            </button>
          </div>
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

      <footer className="footer">
        <div className="footer-inner wrap">
          <div className="footer-top">
            <div className="footer-brand-block">
              <a
                className="brand footer-brand"
                href="#home"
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
              <p className="footer-tagline">
                Nền tảng tra cứu hành trình liên tỉnh minh bạch theo giờ chuẩn Việt Nam (UTC+7).
              </p>
              <span className="footer-scope">
                <span className="lime-dot" aria-hidden="true" />
                Chỉ tra cứu · Không đặt vé hoặc giữ chỗ
              </span>
            </div>

            <div className="footer-columns">
              <div className="footer-col">
                <h3>Điều hướng</h3>
                <ul>
                  <li>
                    <a
                      href="#home"
                      onClick={e => {
                        e.preventDefault()
                        scrollToSection('top')
                      }}
                    >
                      Trang chủ
                    </a>
                  </li>
                  <li>
                    <a
                      href="#search-trip"
                      onClick={e => {
                        e.preventDefault()
                        scrollToSection('search-trip', 'from-stop')
                      }}
                    >
                      Tra cứu chuyến đi
                    </a>
                  </li>
                  <li>
                    <a
                      href="#stops-directory"
                      onClick={e => {
                        e.preventDefault()
                        scrollToSection('stops-directory')
                      }}
                    >
                      Danh mục điểm phục vụ
                    </a>
                  </li>
                  <li>
                    <a
                      href="#process-section"
                      onClick={e => {
                        e.preventDefault()
                        scrollToSection('process-section')
                      }}
                    >
                      Quy trình tra cứu
                    </a>
                  </li>
                </ul>
              </div>

              <div className="footer-col">
                <h3>Phạm vi tra cứu</h3>
                <ul>
                  <li><span>Tìm chuyến theo chặng</span></li>
                  <li><span>Xem chi tiết điểm dừng</span></li>
                  <li><span>Kiểm tra tình trạng ghế</span></li>
                  <li>
                    <a
                      href="#guide"
                      onClick={e => {
                        e.preventDefault()
                        setGuideOpen(true)
                      }}
                    >
                      Hướng dẫn tra cứu công khai
                    </a>
                  </li>
                </ul>
              </div>
            </div>
          </div>

          <div className="footer-bottom">
            <span>Hỗ trợ hành khách · Giờ chuẩn Việt Nam (UTC+7)</span>
            <span>© 2026 BusTrip</span>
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
              <button type="button" className="primary-button" onClick={() => setGuideOpen(false)}>
                Đã hiểu
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  )
}

export default App
