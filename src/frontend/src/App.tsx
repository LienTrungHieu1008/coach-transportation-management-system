import { useEffect, useRef, useState } from 'react'
import { AdminBookingPage } from './features/admin/AdminBookingPage'
import { AdminRouteStopPage } from './features/admin/AdminRouteStopPage'
import { AdminScheduleTripPage } from './features/admin/AdminScheduleTripPage'
import { AdminVehiclePage } from './features/admin/AdminVehiclePage'
import { AiAssistantHubPage } from './features/ai/AiAssistantHubPage'
import { AiChatbotWidget } from './features/ai/AiChatbotWidget'
import { AuthSlotPage } from './features/auth/AuthSlotPage'
import { RegistrationPage } from './features/auth/RegistrationPage'
import { BookingHoldHandoffPage } from './features/booking/BookingHoldHandoffPage'
import { JourneyIcon } from './features/journey/JourneyIcon'
import { DetailsPage, HomePage, ResultsPage, SeatsPage } from './features/journey/JourneyPages'
import { useJourneyState, type JourneyPage, type SelectedTripSummary } from './features/journey/useJourneyState'
import './features/journey/journey.css'
import { MyBookingsPage } from './features/booking/MyBookingsPage'
import { PaymentPage } from './features/booking/PaymentPage'
import { paymentStorage, recoverPayment } from './features/booking/bookingApi'
import { UserProfilePage } from './features/profile/UserProfilePage'
import { getAvatarPreset, getInitials, useUserProfile } from './features/profile/userProfileStore'
import { StaffTripStatusPage } from './features/staff/StaffTripStatusPage'
import type { UpcomingItem } from './features/staff/upcomingDepartures/upcomingDeparturesApi'
import { UpcomingDeparturesPage } from './features/staff/upcomingDepartures/UpcomingDeparturesPage'
import { StaffCheckInPage } from './features/staff/checkIn/StaffCheckInPage'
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
  const [menu, setMenu] = useState<'navigation' | 'account' | null>(null)
  const header = useRef<HTMLElement>(null)
  const [staffTripSelection, setStaffTripSelection] = useState<{ tripId: string; trip: UpcomingItem; accountId: string } | null>(null)
  const [checkInLookupEntry, setCheckInLookupEntry] = useState(0)
  // Trip picked in S01 "Chọn chuyến"; Soát vé (S03) opens on it, only for the same signed-in account.
  const [checkInTrip, setCheckInTrip] = useState<{ tripId: string; trip: UpcomingItem; accountId: string } | null>(null)
  const [previousRoute, setPreviousRoute] = useState(navigation.route)
  if (previousRoute !== navigation.route) {
    setPreviousRoute(navigation.route)
    if (previousRoute === 'staff-checkin') setCheckInTrip(null)
    if (previousRoute === 'staff-trip-status') setStaffTripSelection(null)
  }
  const checkInTripId = checkInTrip && checkInTrip.accountId === session.user?.accountId ? checkInTrip.tripId : null
  const main = useRef<HTMLElement>(null)
  const guideModalRef = useRef<HTMLDivElement>(null)
  const guideTriggerRef = useRef<HTMLElement | null>(null)
  const { profile: userProfile, displayName: userDisplayName } = useUserProfile(session.user)
  const avatarPreset = getAvatarPreset(userProfile.avatarPresetId)
  const userInitials = getInitials(userDisplayName)

  useEffect(() => {
    if (session.user && !recoverPayment(session.user.accountId)) sessionStorage.removeItem(paymentStorage)
  }, [session.user])

  async function handleLogout() {
    setCheckInTrip(null)
    setStaffTripSelection(null)
    setLoggingOut(true)
    setMenu(null)
    try {
      await session.logout()
      sessionStorage.removeItem(paymentStorage)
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
    const close = () => setMenu(null)
    let width = window.innerWidth
    function onResize() {
      if (width !== window.innerWidth) close()
      width = window.innerWidth
    }
    window.addEventListener('hashchange', close)
    window.addEventListener('resize', onResize)
    return () => {
      window.removeEventListener('hashchange', close)
      window.removeEventListener('resize', onResize)
    }
  }, [])

  useEffect(() => {
    if (!menu) return
    if (menu === 'navigation') header.current?.querySelector<HTMLButtonElement>('nav button')?.focus()
    function dismiss(event: Event) {
      if (!header.current?.contains(event.target as Node)) setMenu(null)
    }
    function escape(event: KeyboardEvent) {
      if (event.key !== 'Escape') return
      header.current?.querySelector<HTMLButtonElement>('button[aria-expanded="true"]')?.focus()
      setMenu(null)
    }
    document.addEventListener('keydown', escape)
    document.addEventListener('pointerdown', dismiss)
    document.addEventListener('focusin', dismiss)
    return () => {
      document.removeEventListener('keydown', escape)
      document.removeEventListener('pointerdown', dismiss)
      document.removeEventListener('focusin', dismiss)
    }
  }, [menu])

  function openGuide() {
    guideTriggerRef.current = document.activeElement instanceof HTMLElement ? document.activeElement : null
    setMenu(null)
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
    setMenu(null)
    journey.navigate(next)
    navigation.navigate(next)
    if (next === 'home') {
      window.requestAnimationFrame(() => {
        window.scrollTo({ top: 0, behavior: 'smooth' })
      })
    }
  }

  function scrollToHomeSection(sectionId: string, focusId?: string) {
    setMenu(null)
    if (effectiveRoute !== 'home') {
      journey.navigate('home')
      navigation.navigate('home')
    }
    window.requestAnimationFrame(() => {
      if (sectionId === 'top') {
        window.scrollTo({ top: 0, behavior: 'smooth' })
        if (focusId) {
          document.getElementById(focusId)?.focus({ preventScroll: true })
        }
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
  const isNavigationMenuOpen = menu === 'navigation'
  const isUserMenuOpen = Boolean(session.user) && menu === 'account'
  const hasSessionBanner = Boolean(
    session.notice && !(session.notice.type === 'logged_out' && effectiveRoute !== 'home'),
  )


  return (
    <div className="app-shell">
      <a className="skip-link" href="#main-content">
        Đến nội dung chính
      </a>

      <header ref={header} className={`sk-nav-wrapper ${isBrandOnLight ? 'is-on-light' : ''}`}>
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

          <div className={`sk-nav-pill ${isNavigationMenuOpen ? 'is-open' : ''}`}>
            <nav className="main-nav sk-nav-links" aria-label="Điều hướng chính">
              <button
                type="button"
                className={`sk-nav-link ${isJourneyActive ? 'nav-active' : ''}`}
                onClick={() => navigateJourney('home')}
              >
                Trang chủ
              </button>
              {session.hasRole('PASSENGER') && (
                <button
                  type="button"
                  className={`sk-nav-link ${effectiveRoute === 'my-bookings' ? 'nav-active' : ''}`}
                  onClick={() => {
                    setMenu(null)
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
                    setMenu(null)
                    navigation.navigate('staff-departures')
                  }}
                >
                  Chuyến sắp khởi hành
                </button>
              )}
              {session.hasRole('STAFF') && (
                <button
                  type="button"
                  className={`sk-nav-link ${effectiveRoute === 'staff-checkin' ? 'nav-active' : ''}`}
                  onClick={() => {
                    setMenu(null)
                    setCheckInTrip(null)
                    setCheckInLookupEntry(entry => entry + 1)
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
                    setMenu(null)
                    setStaffTripSelection(null)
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
                    setMenu(null)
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
                    setMenu(null)
                    navigation.navigate('admin-bookings')
                  }}
                >
                  Đặt chỗ
                </button>
              )}
              {session.hasRole('ADMINISTRATOR') && (
                <button
                  type="button"
                  className={`sk-nav-link ${effectiveRoute === 'admin-vehicles' ? 'nav-active' : ''}`}
                  onClick={() => {
                    setMenu(null)
                    navigation.navigate('admin-vehicles')
                  }}
                >
                  Quản lý xe
                </button>
              )}
              {session.hasRole('ADMINISTRATOR') && (
                <button
                  type="button"
                  className={`sk-nav-link ${effectiveRoute === 'admin-routes' ? 'nav-active' : ''}`}
                  onClick={() => {
                    setMenu(null)
                    navigation.navigate('admin-routes')
                  }}
                >
                  Tuyến và trạm
                </button>
              )}
            </nav>

            <div className="session-controls">
              {session.user ? (
                <div className="user-menu">
                  <button
                    type="button"
                    className={`user-menu-trigger ${isUserMenuOpen ? 'is-open' : ''}`}
                    aria-label="Tài khoản"
                    aria-expanded={isUserMenuOpen}
                    aria-controls="header-user-menu"
                    onClick={() => setMenu(isUserMenuOpen ? null : 'account')}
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
                      aria-label="Menu tài khoản"
                    >
                      <button
                        type="button"
                        className="user-menu-item"
                        onClick={() => {
                          setMenu(null)
                          navigation.navigate('profile')
                        }}
                      >
                        <JourneyIcon name="user" />
                        <span>Trang cá nhân</span>
                      </button>
                      <button
                        type="button"
                        className="user-menu-item is-danger"
                        disabled={loggingOut}
                        onClick={() => {
                          setMenu(null)
                          void handleLogout()
                        }}
                      >
                        <JourneyIcon name="logout" />
                        <span>{loggingOut ? 'Đang đăng xuất…' : 'Đăng xuất'}</span>
                      </button>
                    </div>
                  )}
                </div>
              ) : effectiveRoute !== 'login' && effectiveRoute !== 'register' ? (
                <button
                  type="button"
                  aria-label="Đăng nhập"
                  className="sk-action sk-action-light sk-nav-cta session-btn"
                  onClick={() => {
                    setMenu(null)
                    navigation.navigate('login', {
                      returnTo: effectiveRoute,
                    })
                  }}
                >
                  <span>Đăng nhập</span>
                  <span className="sk-action-icon" aria-hidden="true">
                    <JourneyIcon name="user" />
                  </span>
                </button>
              ) : null}
            </div>

            <button
              type="button"
              className="sk-menu-toggle"
              aria-label={isNavigationMenuOpen ? 'Đóng menu điều hướng' : 'Mở menu điều hướng'}
              aria-expanded={isNavigationMenuOpen}
              onClick={() => setMenu(isNavigationMenuOpen ? null : 'navigation')}
            >
              <JourneyIcon name={isNavigationMenuOpen ? 'close' : 'menu'} />
            </button>
          </div>
        </div>
      </header>

      {hasSessionBanner && session.notice && (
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
        className={`${effectiveRoute === 'home' ? 'main-home' : 'main-inner'}${hasSessionBanner ? ' has-session-banner' : ''}`}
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
            <MyBookingsPage key={session.user?.accountId} />
          </RouteGuard>
        )}
        {effectiveRoute === 'payment' && (
          <RouteGuard allowedRoles={['PASSENGER']} returnToRoute="payment">
            <PaymentPage key={session.user?.accountId} />
          </RouteGuard>
        )}
        {effectiveRoute === 'staff-trip-status' && (
          <RouteGuard allowedRoles={['STAFF']} returnToRoute="staff-trip-status">
            <StaffTripStatusPage
              initialTrip={staffTripSelection?.accountId === session.user?.accountId ? staffTripSelection?.trip : undefined}
              onBrowseTrips={() => {
                setStaffTripSelection(null)
                navigation.navigate('staff-departures')
              }}
            />
          </RouteGuard>
        )}
        {effectiveRoute === 'staff-departures' && (
          <RouteGuard allowedRoles={['STAFF']} returnToRoute="staff-departures">
            <UpcomingDeparturesPage
              onOpenTripStatus={(tripId, trip) => {
                if (!session.user) return
                setStaffTripSelection({ tripId, trip, accountId: session.user.accountId })
                navigation.navigate('staff-trip-status')
              }}
              onOpenCheckIn={trip => {
                if (!session.user) return
                setCheckInTrip({ tripId: trip.tripId, trip, accountId: session.user.accountId })
                navigation.navigate('staff-checkin')
              }}
              onAccessLost={status => {
                if (status === 403) {
                  void session.syncSession()
                }
              }}
            />
          </RouteGuard>
        )}
        {effectiveRoute === 'staff-checkin' && (
          <RouteGuard allowedRoles={['STAFF']} returnToRoute="staff-checkin">
            <StaffCheckInPage
              key={checkInLookupEntry}
              initialTripId={checkInTripId}
              initialTrip={checkInTripId ? checkInTrip?.trip : undefined}
              onAccessLost={status => {
                if (status === 403) {
                  void session.syncSession()
                }
              }}
            />
          </RouteGuard>
        )}
        {effectiveRoute === 'admin-dashboard' && (
          <RouteGuard allowedRoles={['ADMINISTRATOR']} returnToRoute="admin-dashboard">
            <AdminScheduleTripPage
              onOpenRoutes={() => {
                setMenu(null)
                navigation.navigate('admin-routes')
              }}
            />
          </RouteGuard>
        )}
        {effectiveRoute === 'admin-bookings' && (
          <RouteGuard allowedRoles={['ADMINISTRATOR']} returnToRoute="admin-bookings">
            <AdminBookingPage />
          </RouteGuard>
        )}
        {effectiveRoute === 'admin-vehicles' && (
          <RouteGuard allowedRoles={['ADMINISTRATOR']} returnToRoute="admin-vehicles">
            <AdminVehiclePage />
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
              onClick={() => scrollToHomeSection('top', 'from-stop')}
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
                  <p className="section-kicker">Hướng dẫn nhanh</p>
                  <h2 id="guide-modal-title">Hướng dẫn tìm chuyến</h2>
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
