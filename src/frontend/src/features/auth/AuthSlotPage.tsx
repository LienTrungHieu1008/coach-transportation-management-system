import { useState, type FormEvent } from 'react'
import { ApiClientError } from '../../shared/api/httpClient'
import { useNavigation } from '../../shared/navigation/navigationContext'
import { APP_ROUTES } from '../../shared/navigation/navigationTypes'
import { useSession } from '../../shared/session/sessionContext'
import { formatRoleLabel } from '../../shared/session/sessionTypes'
import { JourneyIcon } from '../journey/JourneyIcon'
import { AuthBrandPane } from './AuthBrandPane'

type AuthSlotPageProps = {
  onLogoutSuccess?: () => void
}

export function AuthSlotPage({ onLogoutSuccess }: AuthSlotPageProps = {}) {
  const session = useSession()
  const navigation = useNavigation()
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [showPassword, setShowPassword] = useState(false)
  const [submitting, setSubmitting] = useState(false)
  const [errorMessage, setErrorMessage] = useState<string | null>(null)

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!email.trim() || !password) {
      setErrorMessage('Vui lòng nhập đầy đủ email và mật khẩu.')
      return
    }
    setSubmitting(true)
    setErrorMessage(null)
    try {
      await session.login({ email, password })
      const destination =
        navigation.returnTo && navigation.returnTo !== 'login' && navigation.returnTo !== 'register' ? navigation.returnTo : 'home'
      navigation.clearReturnTo()
      navigation.navigate(destination, { replace: true })
    } catch (error) {
      if (error instanceof ApiClientError) {
        if (error.status === 401) {
          setErrorMessage('Email hoặc mật khẩu chưa đúng, hoặc tài khoản đã bị vô hiệu hóa.')
        } else if (error.status === 403) {
          setErrorMessage('Yêu cầu đăng nhập không hợp lệ. Vui lòng tải lại trang và thử lại.')
        } else if (error.status === 429) {
          const seconds = error.retryAfterSeconds
          setErrorMessage(seconds === null
            ? 'Tạm thời không thể đăng nhập. Vui lòng thử lại sau.'
            : 'Tạm thời không thể đăng nhập. Vui lòng thử lại sau ' + seconds + ' giây.')
        } else {
          setErrorMessage(error.message)
        }
      } else {
        setErrorMessage('Không thể đăng nhập lúc này. Vui lòng thử lại.')
      }
    } finally {
      setSubmitting(false)
    }
  }

  async function handleLogout() {
    setSubmitting(true)
    setErrorMessage(null)
    try {
      await session.logout()
      if (onLogoutSuccess) {
        onLogoutSuccess()
      } else {
        navigation.navigate('home', { replace: true, returnTo: null })
      }
    } catch (error) {
      setErrorMessage(
        error instanceof Error && error.message
          ? `Đăng xuất thất bại: ${error.message}`
          : 'Không thể đăng xuất lúc này. Vui lòng thử lại.',
      )
    } finally {
      setSubmitting(false)
    }
  }

  if (session.user) {
    return (
      <section className="page-section auth-page-section wrap">
        <div className="panel handoff-card">
          <span className="section-kicker">PHIÊN ĐĂNG NHẬP HIỆN TẠI</span>
          <h1>Xin chào, {session.user.fullName}</h1>
          <p>
            Vai trò: <b>{formatRoleLabel(session.user.role)}</b>
          </p>
          {errorMessage && (
            <p className="form-notice" role="alert">
              {errorMessage}
            </p>
          )}
          <div className="error-actions">
            <button
              type="button"
              className="primary-button"
              disabled={submitting}
              onClick={() => navigation.navigate(navigation.returnTo && navigation.returnTo !== 'register' && navigation.returnTo !== 'login' ? navigation.returnTo : 'home')}
            >
              Tiếp tục
            </button>
            <button
              type="button"
              className="outline-button"
              disabled={submitting}
              onClick={() => {
                void handleLogout()
              }}
            >
              {submitting ? 'Đang đăng xuất…' : 'Đăng xuất'}
            </button>
          </div>
        </div>
      </section>
    )
  }

  return (
    <section className="page-section auth-page-section wrap">
      <div className="auth-split-card">
        <AuthBrandPane />
        <div className="auth-form-pane">
          <div className="auth-form-inner">
            <div className="auth-form-header">
              <h1>Đăng nhập vào BusTrip</h1>
              <span className="auth-logo-badge" aria-hidden="true">
                <JourneyIcon name="bus" />
              </span>
            </div>
            {navigation.returnTo &&
              navigation.returnTo !== 'home' &&
              navigation.returnTo !== 'login' &&
              navigation.returnTo !== 'register' && (
                <p className="state-message" role="status">
                  <span>
                    Sau khi đăng nhập, bạn sẽ quay lại màn hình{' '}
                    <b>{APP_ROUTES[navigation.returnTo].label}</b>.
                  </span>
                </p>
              )}
            <form className="auth-form" onSubmit={handleSubmit}>
              <div className="field auth-field">
                <label htmlFor="auth-email">Email</label>
                <input
                  id="auth-email"
                  type="email"
                  autoComplete="email"
                  value={email}
                  onChange={e => setEmail(e.target.value)}
                  disabled={submitting}
                  placeholder="Ví dụ: passenger@gmail.com"
                />
              </div>
              <div className="field auth-field">
                <label htmlFor="auth-password">Mật khẩu</label>
                <div className="auth-password-wrap">
                  <input
                    id="auth-password"
                    type={showPassword ? 'text' : 'password'}
                    autoComplete="current-password"
                    value={password}
                    onChange={e => setPassword(e.target.value)}
                    disabled={submitting}
                    placeholder="Nhập mật khẩu"
                  />
                  <button
                    type="button"
                    className="auth-password-toggle"
                    onClick={() => setShowPassword(current => !current)}
                    aria-label={showPassword ? 'Ẩn mật khẩu' : 'Hiện mật khẩu'}
                    aria-pressed={showPassword}
                    disabled={submitting}
                  >
                    <JourneyIcon name={showPassword ? 'eyeOff' : 'eye'} />
                  </button>
                </div>
              </div>
              {errorMessage && (
                <p className="form-notice auth-form-notice" role="alert">
                  {errorMessage}
                </p>
              )}
              <button type="submit" className="auth-submit-btn" disabled={submitting}>
                {submitting ? 'Đang đăng nhập…' : 'Đăng nhập'}
              </button>
            </form>
            <div className="auth-switch-divider">
              <p className="auth-switch-row">
                <span>Chưa có tài khoản?</span>
                <button
                  type="button"
                  className="auth-inline-btn"
                  disabled={submitting}
                  onClick={() => navigation.navigate('register')}
                >
                  Đăng kí
                </button>
              </p>
            </div>
          </div>
        </div>
      </div>
      <button type="button" className="back-link auth-back-link" onClick={() => navigation.navigate('home')}>
        <JourneyIcon name="arrowLeft" className="btn-arrow-left" />
        <span>Quay lại tìm chuyến</span>
      </button>
    </section>
  )
}
