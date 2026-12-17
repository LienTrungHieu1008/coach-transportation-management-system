import { AdminBookingPage } from './features/admin/AdminBookingPage'
import { useEffect, useRef, useState } from 'react'
import { AdminScheduleTripPage } from './features/admin/AdminScheduleTripPage'
import { AdminRouteStopPage } from './features/admin/AdminRouteStopPage'
import { AiAssistantHubPage } from './features/ai/AiAssistantHubPage'
import { AuthSlotPage } from './features/auth/AuthSlotPage'
import { RegistrationPage } from './features/auth/RegistrationPage'
import { StaffTripStatusPage } from './features/staff/StaffTripStatusPage'
import { BookingHoldHandoffPage } from './features/booking/BookingHoldHandoffPage'
import { JourneyIcon } from './features/journey/JourneyIcon'
import { DetailsPage, HomePage, ResultsPage, SeatsPage } from './features/journey/JourneyPages'
import { useJourneyState, type JourneyPage, type SelectedTripSummary } from './features/journey/useJourneyState'
import './features/journey/journey.css'
import { FeatureSlotPage } from './features/slots/FeatureSlotPage'
import type { SeatAvailability } from './shared/api/journeyTypes'
import { BookingDraftProvider } from './shared/booking/BookingDraftProvider'
import { useBookingDraft } from './shared/booking/bookingDraftContext'
import type { SelectedSeatDraft } from './shared/booking/bookingHandoffTypes'
import { NavigationProvider } from './shared/navigation/NavigationProvider'
import { useNavigation } from './shared/navigation/navigationContext'
import { UpcomingDeparturesPage } from './features/staff/upcomingDepartures/UpcomingDeparturesPage'
import { RouteGuard } from './shared/navigation/RouteGuard'
import { SessionProvider } from './shared/session/SessionProvider'
import { useSession } from './shared/session/sessionContext'
import { formatRoleLabel } from './shared/session/sessionTypes'

function AppShell() {
  const journey = useJourneyState()
  const session = useSession()
  const navigation = useNavigation()
  const bookingDraft = useBookingDraft()
  const [loggingOut, setLoggingOut] = useState(false)
  const main = useRef<HTMLElement>(null)

  async function handleLogout() {
    setLoggingOut(true)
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

  const selected = journey.detail.data?.selectedSegment

  function navigateJourney(next: JourneyPage) {
    journey.navigate(next)
    navigation.navigate(next)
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

  return (
    <div className="app-shell">
      <a className="skip-link" href="#main-content">
        Đến nội dung chính
      </a>
      <header className="topbar">
        <a
          className="brand"
          href="#home"
          onClick={e => {
            e.preventDefault()
            navigateJourney('home')
          }}
        >
          <span className="brand-mark">
            <JourneyIcon name="bus" />
          </span>
          <span>
            <b>BusTrip</b>
            <small>Hành trình của bạn</small>
          </span>
        </a>
        <nav className="main-nav" aria-label="Điều hướng chính">
          <button
            type="button"
            className={isJourneyActive ? 'nav-active' : undefined}
            onClick={() => navigateJourney('home')}
          >
            Tìm chuyến
          </button>
          <button
            type="button"
            className={effectiveRoute === 'ai-assistant' ? 'nav-active' : undefined}
            onClick={() => navigation.navigate('ai-assistant')}
          >
            Trợ lý AI
          </button>
          {session.hasRole('PASSENGER') && (
            <button
              type="button"
              className={effectiveRoute === 'my-bookings' ? 'nav-active' : undefined}
              onClick={() => navigation.navigate('my-bookings')}
            >
              Đặt chỗ của tôi
            </button>
          )}
          {session.hasRole('STAFF') && (
            <button
              type="button"
              className={effectiveRoute === 'staff-departures' ? 'nav-active' : undefined}
              onClick={() => navigation.navigate('staff-departures')}
            >
              Chuyến sắp khởi hành
            </button>
          )}
          {session.hasRole('STAFF', 'ADMINISTRATOR') && (
            <button
              type="button"
              className={effectiveRoute === 'staff-checkin' ? 'nav-active' : undefined}
              onClick={() => navigation.navigate('staff-checkin')}
            >
              Soát vé
            </button>
          )}
          {session.hasRole('STAFF') && (
            <button
              type="button"
              className={effectiveRoute === 'staff-trip-status' ? 'nav-active' : undefined}
              onClick={() => navigation.navigate('staff-trip-status')}
            >
              Trạng thái chuyến
            </button>
          )}
          {session.hasRole('ADMINISTRATOR') && (
            <button
              type="button"
              className={effectiveRoute === 'admin-dashboard' ? 'nav-active' : undefined}
              onClick={() => navigation.navigate('admin-dashboard')}
            >
              Quản trị
            </button>
          )}
          {session.hasRole('ADMINISTRATOR') && (
            <button type="button" className={effectiveRoute === 'admin-bookings' ? 'nav-active' : undefined}
              onClick={() => navigation.navigate('admin-bookings')}>Đặt chỗ</button>
          )}
          {session.hasRole('ADMINISTRATOR') && (
            <button type="button" className={effectiveRoute === 'admin-routes' ? 'nav-active' : undefined}
              onClick={() => navigation.navigate('admin-routes')}>Tuyến và trạm</button>
          )}
        </nav>
        <div className="session-controls">
          <span className="role-label">
            {session.user
              ? `${session.user.fullName} · ${formatRoleLabel(session.user.role)}`
              : 'Hành khách · Xem công khai'}
          </span>
          {session.user ? (
            <button
              type="button"
              className="outline-button session-btn"
              disabled={loggingOut}
              onClick={() => {
                void handleLogout()
              }}
            >
              {loggingOut ? 'Đang đăng xuất…' : 'Đăng xuất'}
            </button>
          ) : effectiveRoute !== 'login' ? (
            <button
              type="button"
              className="outline-button session-btn"
              onClick={() => navigation.navigate('login', { returnTo: effectiveRoute === 'register' ? null : effectiveRoute })}
            >
              Đăng nhập
            </button>
          ) : null}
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

      <main id="main-content" ref={main} tabIndex={-1}>
        {effectiveRoute === 'home' && (
          <HomePage
            criteria={journey.draftCriteria}
            setCriteria={journey.setDraftCriteria}
            catalogue={journey.catalogue}
            onSubmit={handleSubmitSearch}
            onRetry={() => journey.retry('catalogue')}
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
      </main>

      <footer className="footer">
        <a
          className="brand footer-brand"
          href="#home"
          onClick={e => {
            e.preventDefault()
            navigateJourney('home')
          }}
        >
          <span className="brand-mark">
            <JourneyIcon name="bus" />
          </span>
          <b>BusTrip</b>
        </a>
        <span>Tra cứu chuyến · Chi tiết · Tình trạng ghế · Giữ ghế</span>
        <span>Khung dùng chung PA5 · Session/CSRF & điều hướng theo vai trò</span>
      </footer>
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
