import { useEffect, useRef, useState } from 'react'
import { AdminBookingPage } from './features/admin/AdminBookingPage'
import { AdminRouteStopPage } from './features/admin/AdminRouteStopPage'
import { AdminScheduleTripPage } from './features/admin/AdminScheduleTripPage'
import { AiAssistantHubPage } from './features/ai/AiAssistantHubPage'
import { AiChatbotWidget } from './features/ai/AiChatbotWidget'
import { AuthSlotPage } from './features/auth/AuthSlotPage'
import { RegistrationPage } from './features/auth/RegistrationPage'
import { BookingHoldHandoffPage } from './features/booking/BookingHoldHandoffPage'
import { JourneyIcon } from './features/journey/JourneyIcon'
import { DetailsPage, HomePage, ResultsPage, SeatsPage } from './features/journey/JourneyPages'
import { useJourneyState, type JourneyPage, type SelectedTripSummary } from './features/journey/useJourneyState'
import './features/journey/journey.css'
import { FeatureSlotPage } from './features/slots/FeatureSlotPage'
import { UserProfilePage } from './features/profile/UserProfilePage'
import { getAvatarPreset, getInitials, useUserProfile } from './features/profile/userProfileStore'
import { StaffTripStatusPage } from './features/staff/StaffTripStatusPage'
import { UpcomingDeparturesPage } from './features/staff/upcomingDepartures/UpcomingDeparturesPage'
import type { SeatAvailability } from './shared/api/journeyTypes'
import { BookingDraftProvider } from './shared/booking/BookingDraftProvider'
import { useBookingDraft } from './shared/booking/bookingDraftContext'
import type { SelectedSeatDraft } from './shared/booking/bookingHandoffTypes'
import { NavigationProvider } from './shared/navigation/NavigationProvider'
import { useNavigation } from './shared/navigation/navigationContext'
import { RouteGuard } from './shared/navigation/RouteGuard'
import { SessionProvider } from './shared/session/SessionProvider'
import { useSession } from './shared/session/sessionContext'

const FOCUSABLE_SELECTOR =
  'button:not(:disabled), [href], input:not(:disabled), select:not(:disabled), textarea:not(:disabled), [tabindex]:not([tabindex="-1"])'

function AppShell() {
  const journey = useJourneyState()
  const session = useSession()
  const navigation = useNavigation()
  const bookingDraft = useBookingDraft()
  const [loggingOut, setLoggingOut] = useState(false)
  const [guideOpen, setGuideOpen] = useState(false)
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false)
  const [userMenuOpen, setUserMenuOpen] = useState(false)
  const main = useRef<HTMLElement>(null)
  const userMenuRef = useRef<HTMLDivElement>(null)
  const guideModalRef = useRef<HTMLDivElement>(null)
  const guideTriggerRef = useRef<HTMLElement | null>(null)
  const { profile: userProfile, displayName: userDisplayName } = useUserProfile(session.user)
  const avatarPreset = getAvatarPreset(userProfile.avatarPresetId)
  const userInitials = getInitials(userDisplayName)

  async function handleLogout() {
    setLoggingOut(true)
    setMobileMenuOpen(false)
    try {
      await session.logout()
      journey.navigate('home')
      navigation.navigate('home', { replace: true, returnTo: null })
    } catch (error) {
      session.setNotice({
        type: 'error',
        message:
          error instanceof Error && error.message
            ? `Đăng xuất thất bại: ${error.message}`
            : 'Không thể đăng xuất lúc này. Vui lòng thử lại.',
      })
    } finally {
      setLoggingOut(false)
    }
  }

  useEffect(() => {
    main.current?.focus()
  }, [navigation.route, journey.page])

  useEffect(() => {
    if (!guideOpen) return
    const dialog = guideModalRef.current
    dialog?.focus()

    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault()
        setGuideOpen(false)
        guideTriggerRef.current?.focus()
        return
      }
      if (event.key !== 'Tab' || !dialog) return
      const focusables = Array.from(dialog.querySelectorAll<HTMLElement>(FOCUSABLE_SELECTOR))
      if (focusables.length === 0) {
        event.preventDefault()
        dialog.focus()
        return
      }
      const first = focusables[0]
      const last = focusables[focusables.length - 1]
      const active = document.activeElement
      if (event.shiftKey) {
        if (active === first || active === dialog || !dialog.contains(active)) {
          event.preventDefault()
          last.focus()
        }
      } else if (active === last || !dialog.contains(active)) {
        event.preventDefault()
        first.focus()
      }
    }

    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [guideOpen])

  useEffect(() => {
    if (!mobileMenuOpen) return
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') setMobileMenuOpen(false)
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [mobileMenuOpen])

  const isUserMenuOpen = Boolean(session.user) && userMenuOpen
  useEffect(() => {
    if (!isUserMenuOpen) return
    const onPointerDown = (event: MouseEvent) => {
      if (userMenuRef.current && !userMenuRef.current.contains(event.target as Node)) {
        setUserMenuOpen(false)
      }
    }
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') setUserMenuOpen(false)
    }
    document.addEventListener('mousedown', onPointerDown)
    window.addEventListener('keydown', onKeyDown)
    return () => {
      document.removeEventListener('mousedown', onPointerDown)
      window.removeEventListener('keydown', onKeyDown)
    }
  }, [isUserMenuOpen])

  function openGuide() {
    guideTriggerRef.current = document.activeElement instanceof HTMLElement ? document.activeElement : null
    setMobileMenuOpen(false)
    setGuideOpen(true)
  }

  function closeGuide() {
    setGuideOpen(false)
    const trigger = guideTriggerRef.current
    guideTriggerRef.current = null
    trigger?.focus()
  }

  const selected = journey.detail.data?.selectedSegment

  function navigateJourney(next: JourneyPage) {
    setMobileMenuOpen(false)
    journey.navigate(next)
    navigation.navigate(next)
  }

  function scrollToHomeSection(sectionId: string, focusId?: string) {
    setMobileMenuOpen(false)
    if (effectiveRoute !== 'home') {
      journey.navigate('home')
      navigation.navigate('home')
    }
    window.requestAnimationFrame(() => {
      if (sectionId === 'top') {
        window.scrollTo({ top: 0, behavior: 'smooth' })
        return
      }
      const section = document.getElementById(sectionId)
      section?.scrollIntoView({ behavior: 'smooth', block: 'start' })
      if (focusId) {
        document.getElementById(focusId)?.focus()
      }
    })
  }

  function handleSubmitSearch() {
    journey.submitSearch()
    navigation.navigate('results')
  }

  function handleSelectTrip(trip: SelectedTripSummary) {
    journey.selectTrip(trip)
    navigation.navigate('details')
  }

  function handleOpenSeats() {
    if (
      journey.detail.data?.bookingEligibility.allowed &&
      journey.detail.data.selectedSegment &&
      journey.selectedTrip &&
      journey.detail.data.selectedSegment.fareAmountVnd !== null
    ) {
      journey.openSeats()
      navigation.navigate('seats')
    }
  }

  function handleContinueToHold(seats: SelectedSeatDraft[], availability: SeatAvailability) {
    if (!journey.selectedTrip || !selected) return
    const stopName = (id: string) =>
      journey.detail.data?.stops.find(s => s.stop.id === id)?.stop.name ?? id

    bookingDraft.setDraft({
      tripId: journey.selectedTrip.tripId,
      routeName: journey.detail.data?.route?.name ?? journey.selectedTrip.route.name,
      fromStopId: selected.fromStopId,
      fromStopName: stopName(selected.fromStopId),
      toStopId: selected.toStopId,
      toStopName: stopName(selected.toStopId),
      boardingTime: selected.boardingTime,
      alightingTime: selected.alightingTime,
      farePerSeatVnd: selected.fareAmountVnd,
      bookingClosesAt: availability.bookingClosesAt,
      seats,
      capturedAt: availability.serverTime,
    })
    navigation.navigate('booking-hold')
  }

  function handleReturnToSeats() {
    if (journey.selectedTrip && selected) {
      navigateJourney('seats')
    } else {
      navigateJourney('home')
    }
  }

  // Fallback to 'home' if the hash points to a mid-journey step without in-memory journey state.
  const effectiveRoute =
    (navigation.route === 'register' && !!session.user) ||
    (navigation.route === 'results' && !journey.submittedCriteria) ||
    (navigation.route === 'details' && !journey.selectedTrip) ||
    (navigation.route === 'seats' && (!journey.selectedTrip || !selected))
      ? 'home'
      : navigation.route

  const { notice, clearNotice } = session

  useEffect(() => {
    if (effectiveRoute !== navigation.route) {
      navigation.navigate(effectiveRoute, { replace: true })
    }
  }, [effectiveRoute, navigation])

  useEffect(() => {
    if (notice?.type === 'logged_out' && effectiveRoute !== 'home') {
      clearNotice()
    }
  }, [effectiveRoute, notice, clearNotice])

  const isJourneyActive =
    effectiveRoute === 'home' ||
    effectiveRoute === 'results' ||
    effectiveRoute === 'details' ||
    effectiveRoute === 'seats'

  const isBrandOnLight = effectiveRoute !== 'home'

  return (
    <div className="app-shell">
      <a className="skip-link" href="#main-content">
        Đến nội dung chính
      </a>

      {/* Skilens Floating Glass Navigation Header with Role-Based Menu & Session Controls */}
      <header className={`sk-nav-wrapper ${isBrandOnLight ? 'is-on-light' : ''}`}>
        <div className="sk-nav-inner">
          <div className="sk-brand-dock">
            <a
              className="brand"
              href="#home"
              onClick={e => {
                e.preventDefault()
                navigateJourney('home')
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
          </div>

          <div className={`sk-nav-pill ${mobileMenuOpen ? 'is-open' : ''}`}>
            <nav className="main-nav sk-nav-links" aria-label="Điều hướng chính">
              <button
                type="button"
                className={`sk-nav-link ${isJourneyActive ? 'nav-active' : ''}`}
                onClick={() => navigateJourney('home')}
              >
                Tìm chuyến
              </button>
              {session.hasRole('PASSENGER') && (
                <button
                  type="button"
                  className={`sk-nav-link ${effectiveRoute === 'my-bookings' ? 'nav-active' : ''}`}
                  onClick={() => {
                    setMobileMenuOpen(false)
                    navigation.navigate('my-bookings')
                  }}
                >
                  Đặt chỗ của tôi
                </button>
              )}
              {session.hasRole('STAFF') && (
                <button
                  type="button"
                  className={`sk-nav-link ${effectiveRoute === 'staff-departures' ? 'nav-active' : ''}`}
                  onClick={() => {
                    setMobileMenuOpen(false)
                    navigation.navigate('staff-departures')
                  }}
                >
                  Chuyến sắp khởi hành
                </button>
              )}
              {session.hasRole('STAFF', 'ADMINISTRATOR') && (
                <button
                  type="button"
                  className={`sk-nav-link ${effectiveRoute === 'staff-checkin' ? 'nav-active' : ''}`}
                  onClick={() => {
                    setMobileMenuOpen(false)
                    navigation.navigate('staff-checkin')
                  }}
                >
                  Soát vé
                </button>
              )}
              {session.hasRole('STAFF') && (
                <button
                  type="button"
                  className={`sk-nav-link ${effectiveRoute === 'staff-trip-status' ? 'nav-active' : ''}`}
                  onClick={() => {
                    setMobileMenuOpen(false)
                    navigation.navigate('staff-trip-status')
                  }}
                >
                  Trạng thái chuyến
                </button>
              )}
              {session.hasRole('ADMINISTRATOR') && (
                <button
                  type="button"
                  className={`sk-nav-link ${effectiveRoute === 'admin-dashboard' ? 'nav-active' : ''}`}
                  onClick={() => {
                    setMobileMenuOpen(false)
                    navigation.navigate('admin-dashboard')
                  }}
                >
                  Quản trị
                </button>
              )}
              {session.hasRole('ADMINISTRATOR') && (
                <button
                  type="button"
                  className={`sk-nav-link ${effectiveRoute === 'admin-bookings' ? 'nav-active' : ''}`}
                  onClick={() => {
                    setMobileMenuOpen(false)
                    navigation.navigate('admin-bookings')
                  }}
                >
                  Đặt chỗ
                </button>
              )}
              {session.hasRole('ADMINISTRATOR') && (
                <button
                  type="button"
                  className={`sk-nav-link ${effectiveRoute === 'admin-routes' ? 'nav-active' : ''}`}
                  onClick={() => {
                    setMobileMenuOpen(false)
                    navigation.navigate('admin-routes')
                  }}
                >
                  Tuyến và trạm
                </button>
              )}
            </nav>

            <div className="session-controls">
              {session.user ? (
                <div className="user-menu" ref={userMenuRef}>
                  <button
                    type="button"
                    className={`user-menu-trigger ${isUserMenuOpen ? 'is-open' : ''}`}
                    aria-haspopup="menu"
                    aria-expanded={isUserMenuOpen}
                    aria-controls="header-user-menu"
                    onClick={() => setUserMenuOpen(open => !open)}
                  >
                    <span className="user-menu-greeting">Xin chào, {userDisplayName}!</span>
                    <span
                      className="user-avatar"
                      aria-hidden="true"
                      style={
                        userProfile.avatarDataUrl
                          ? undefined
                          : { background: avatarPreset.background, color: avatarPreset.color }
                      }
                    >
                      {userProfile.avatarDataUrl ? (
                        <img src={userProfile.avatarDataUrl} alt="" />
                      ) : (
                        <span>{userInitials}</span>
                      )}
                    </span>
                    <svg
                      className="user-menu-chevron"
                      viewBox="0 0 24 24"
                      aria-hidden="true"
                      fill="none"
                      stroke="currentColor"
                      strokeWidth="2"
                      strokeLinecap="round"
                      strokeLinejoin="round"
                    >
                      <path d="m6 9 6 6 6-6" />
                    </svg>
                  </button>

                  {isUserMenuOpen && (
                    <div
                      id="header-user-menu"
                      className="user-menu-dropdown"
                      role="menu"
                      aria-label="Menu tài khoản"
                    >
                      <button
                        type="button"
                        role="menuitem"
                        className="user-menu-item"
                        onClick={() => {
                          setUserMenuOpen(false)
                          setMobileMenuOpen(false)
                          navigation.navigate('profile')
                        }}
                      >
                        <JourneyIcon name="user" />
                        <span>Trang cá nhân</span>
                      </button>
                      <button
                        type="button"
                        role="menuitem"
                        className="user-menu-item is-danger"
                        disabled={loggingOut}
                        onClick={() => {
                          setUserMenuOpen(false)
                          void handleLogout()
                        }}
                      >
                        <JourneyIcon name="logout" />
                        <span>{loggingOut ? 'Đang đăng xuất…' : 'Đăng xuất'}</span>
                      </button>
                    </div>
                  )}
                </div>
              ) : (
                <button
                  type="button"
                  className="sk-action sk-action-light sk-nav-cta session-btn"
                  onClick={() => {
                    setMobileMenuOpen(false)
                    navigation.navigate('login', {
                      returnTo:
                        effectiveRoute === 'login' || effectiveRoute === 'register'
                          ? null
                          : effectiveRoute,
                    })
                  }}
                >
                  <span>Đăng nhập</span>
                  <span className="sk-action-icon" aria-hidden="true">
                    <JourneyIcon name="user" />
                  </span>
                </button>
              )}
            </div>

            <button
              type="button"
              className="sk-menu-toggle"
              aria-label={mobileMenuOpen ? 'Đóng menu điều hướng' : 'Mở menu điều hướng'}
              aria-expanded={mobileMenuOpen}
              onClick={() => setMobileMenuOpen(open => !open)}
            >
              <JourneyIcon name={mobileMenuOpen ? 'close' : 'menu'} />
            </button>
          </div>
        </div>
      </header>

      {session.notice && !(session.notice.type === 'logged_out' && effectiveRoute !== 'home') && (
        <div
          className={
            session.notice.type === 'error'
              ? 'session-banner session-banner-error'
              : 'session-banner'
          }
          role={session.notice.type === 'error' ? 'alert' : 'status'}
        >
          <span>{session.notice.message}</span>
          <button type="button" className="outline-button session-btn" onClick={session.clearNotice}>
            Đóng
          </button>
        </div>
      )}

      <main
        id="main-content"
        ref={main}
        tabIndex={-1}
        className={effectiveRoute === 'home' ? 'main-home' : 'main-inner'}
      >
        {effectiveRoute === 'home' && (
          <HomePage
            criteria={journey.draftCriteria}
            setCriteria={journey.setDraftCriteria}
            catalogue={journey.catalogue}
            onSubmit={handleSubmitSearch}
            onRetry={() => journey.retry('catalogue')}
            onOpenGuide={openGuide}
            isAuthenticated={Boolean(session.user)}
            preferredBoardingStop={userProfile.preferredBoardingStop}
          />
        )}
        {effectiveRoute === 'results' && journey.submittedCriteria && (
          <ResultsPage
            criteria={journey.submittedCriteria}
            state={journey.search}
            onNavigate={navigateJourney}
            onSelectTrip={handleSelectTrip}
            onPage={journey.changeSearchPage}
            onRetry={() => journey.retry('search')}
          />
        )}
        {effectiveRoute === 'details' && (
          <DetailsPage
            state={journey.detail}
            onNavigate={navigateJourney}
            onRetry={() => journey.retry('detail')}
            onOpenSeats={handleOpenSeats}
          />
        )}
        {effectiveRoute === 'seats' && journey.selectedTrip && selected && (
          <SeatsPage
            selection={{
              tripId: journey.selectedTrip.tripId,
              fromStopId: selected.fromStopId,
              toStopId: selected.toStopId,
            }}
            onNavigate={navigateJourney}
            onContinueToHold={handleContinueToHold}
          />
        )}
        {effectiveRoute === 'login' && (
          <AuthSlotPage
            onLogoutSuccess={() => {
              journey.navigate('home')
              navigation.navigate('home', { replace: true, returnTo: null })
            }}
          />
        )}
        {effectiveRoute === 'register' && <RegistrationPage />}
        {effectiveRoute === 'booking-hold' && (
          <RouteGuard
            allowedRoles={['PASSENGER']}
            returnToRoute="booking-hold"
            title="Đăng nhập để giữ ghế"
          >
            <BookingHoldHandoffPage onReturnToSeats={handleReturnToSeats} />
          </RouteGuard>
        )}
        {effectiveRoute === 'my-bookings' && (
          <RouteGuard allowedRoles={['PASSENGER']} returnToRoute="my-bookings">
            <FeatureSlotPage routeId="my-bookings" />
          </RouteGuard>
        )}
        {effectiveRoute === 'payment' && (
          <RouteGuard allowedRoles={['PASSENGER']} returnToRoute="payment">
            <FeatureSlotPage routeId="payment" />
          </RouteGuard>
        )}
        {effectiveRoute === 'staff-trip-status' && (
          <RouteGuard allowedRoles={['STAFF']} returnToRoute="staff-trip-status">
            <StaffTripStatusPage />
          </RouteGuard>
        )}
        {effectiveRoute === 'staff-departures' && (
          <RouteGuard allowedRoles={['STAFF']} returnToRoute="staff-departures">
            <UpcomingDeparturesPage
              onAccessLost={status => {
                if (status === 403) {
                  void session.syncSession()
                }
              }}
            />
          </RouteGuard>
        )}
        {effectiveRoute === 'staff-checkin' && (
          <RouteGuard allowedRoles={['STAFF', 'ADMINISTRATOR']} returnToRoute="staff-checkin">
            <FeatureSlotPage routeId="staff-checkin" />
          </RouteGuard>
        )}
        {effectiveRoute === 'admin-dashboard' && (
          <RouteGuard allowedRoles={['ADMINISTRATOR']} returnToRoute="admin-dashboard">
            <AdminScheduleTripPage />
          </RouteGuard>
        )}
        {effectiveRoute === 'admin-bookings' && (
          <RouteGuard allowedRoles={['ADMINISTRATOR']} returnToRoute="admin-bookings">
            <AdminBookingPage />
          </RouteGuard>
        )}
        {effectiveRoute === 'admin-routes' && (
          <RouteGuard allowedRoles={['ADMINISTRATOR']} returnToRoute="admin-routes">
            <AdminRouteStopPage />
          </RouteGuard>
        )}
        {effectiveRoute === 'ai-assistant' && (
          <AiAssistantHubPage
            onSelectTrip={handleSelectTrip}
            onOpenManualSearch={() => navigateJourney('home')}
          />
        )}
        {effectiveRoute === 'profile' && (
          <RouteGuard returnToRoute="profile" title="Đăng nhập để xem trang cá nhân">
            <UserProfilePage
              key={session.user?.accountId ?? 'anon'}
              stops={journey.catalogue.data ?? []}
              onSelectPreferredStop={stopId =>
                journey.setDraftCriteria({ ...journey.draftCriteria, fromStopId: stopId })
              }
            />
          </RouteGuard>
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
              onClick={() => scrollToHomeSection('search-trip', 'from-stop')}
            >
              <span>Tìm chuyến ngay</span>
              <span className="sk-action-icon" aria-hidden="true">
                <JourneyIcon name="arrowUpRight" className="btn-arrow-diag" />
              </span>
            </button>
          </div>

          <nav className="sk-footer-mid sk-footer-nav" aria-label="Điều hướng nhanh">
            <small className="sk-footer-nav-label">Điều hướng nhanh</small>
            <div className="sk-footer-inline-links">
              <a
                href="#about"
                onClick={e => {
                  e.preventDefault()
                  scrollToHomeSection('about')
                }}
              >
                <span>Giới thiệu</span>
                <JourneyIcon name="arrowUpRight" className="sk-footer-link-icon" />
              </a>
              <a
                href="#work"
                onClick={e => {
                  e.preventDefault()
                  scrollToHomeSection('work')
                }}
              >
                <span>Tuyến nổi bật</span>
                <JourneyIcon name="arrowUpRight" className="sk-footer-link-icon" />
              </a>
              <a
                href="#services"
                onClick={e => {
                  e.preventDefault()
                  scrollToHomeSection('services')
                }}
              >
                <span>Dịch vụ</span>
                <JourneyIcon name="arrowUpRight" className="sk-footer-link-icon" />
              </a>
              <a
                href="#faq"
                onClick={e => {
                  e.preventDefault()
                  scrollToHomeSection('faq')
                }}
              >
                <span>Hỏi đáp</span>
                <JourneyIcon name="arrowUpRight" className="sk-footer-link-icon" />
              </a>
            </div>
          </nav>

          <div className="sk-footer-bottom">
            <a
              className="brand footer-brand"
              href="#home"
              onClick={e => {
                e.preventDefault()
                navigateJourney('home')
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
            if (e.target === e.currentTarget) closeGuide()
          }}
        >
          <div
            ref={guideModalRef}
            tabIndex={-1}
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
                onClick={closeGuide}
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
                <span>Bạn có thể chọn điểm đón quen thuộc bằng cách vào <strong>Trang cá nhân → Tùy chọn & Thông báo → Điểm xuất phát quen thuộc.</strong></span>
              </li>
              <li>
                <span className="modal-bullet" aria-hidden="true"><JourneyIcon name="check" /></span>
                <span>Mọi mốc giờ khởi hành, điểm dừng và đóng bán đều hiển thị theo giờ Việt Nam.</span>
              </li>
            </ul>
            <div className="modal-actions">
              <button type="button" className="sk-action sk-action-dark" onClick={closeGuide}>
                <span>Đã hiểu</span>
                <span className="sk-action-icon" aria-hidden="true">
                  <JourneyIcon name="check" />
                </span>
              </button>
            </div>
          </div>
        </div>
      )}
      <AiChatbotWidget
        onSelectTrip={handleSelectTrip}
        onOpenManualSearch={() => navigateJourney('home')}
        currentRoute={effectiveRoute}
      />
    </div>
  )
}

function App() {
  return (
    <SessionProvider>
      <NavigationProvider>
        <BookingDraftProvider>
          <AppShell />
        </BookingDraftProvider>
      </NavigationProvider>
    </SessionProvider>
  )
}

export default App
