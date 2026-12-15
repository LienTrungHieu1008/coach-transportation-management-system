import { useState, type FormEvent } from 'react'
import { ApiClientError } from '../../shared/api/httpClient'
import { useNavigation } from '../../shared/navigation/navigationContext'
import { APP_ROUTES } from '../../shared/navigation/navigationTypes'
import { useSession } from '../../shared/session/sessionContext'
import { formatRoleLabel } from '../../shared/session/sessionTypes'

type AuthSlotPageProps = {
  onLogoutSuccess?: () => void
}

export function AuthSlotPage({ onLogoutSuccess }: AuthSlotPageProps = {}) {
  const session = useSession()
  const navigation = useNavigation()
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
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
          setErrorMessage('Yêu cầu đăng nhập bị từ chối (lỗi quyền hoặc mã bảo vệ phiên CSRF).')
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
      <section className="page-section">
        <div className="panel handoff-card">
          <span className="section-kicker">PHIÊN ĐĂNG NHẬP HIỆN TẠI</span>
          <h1>Xin chào, {session.user.fullName}</h1>
          <p>
            Vai trò: <b>{formatRoleLabel(session.user.role)}</b> ({session.user.role})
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
    <section className="page-section">
      <button type="button" className="back-link" onClick={() => navigation.navigate('home')}>
        ← Quay lại tìm chuyến
      </button>
      <div className="panel handoff-card">
        <span className="section-kicker">ĐĂNG NHẬP · P02</span>
        <h1>Đăng nhập tài khoản</h1>
        {navigation.returnTo && navigation.returnTo !== 'register' && navigation.returnTo !== 'login' && (
          <p className="state-message" role="status">
            Sau khi đăng nhập, bạn sẽ quay lại màn hình <b>{APP_ROUTES[navigation.returnTo].label}</b>.
          </p>
        )}
        <form className="handoff-form" onSubmit={handleSubmit}>
          <div className="field">
            <label htmlFor="auth-email">Email</label>
            <input
              id="auth-email"
              type="email"
              autoComplete="email"
              value={email}
              onChange={e => setEmail(e.target.value)}
              disabled={submitting}
              placeholder="passenger@example.com"
            />
          </div>
          <div className="field">
            <label htmlFor="auth-password">Mật khẩu</label>
            <input
              id="auth-password"
              type="password"
              autoComplete="current-password"
              value={password}
              onChange={e => setPassword(e.target.value)}
              disabled={submitting}
              placeholder="Nhập mật khẩu"
            />
          </div>
          {errorMessage && (
            <p className="form-notice" role="alert">
              {errorMessage}
            </p>
          )}
          <div className="error-actions">
            <button type="submit" className="primary-button" disabled={submitting}>
              {submitting ? 'Đang đăng nhập…' : 'Đăng nhập'}
            </button>
          </div>
        </form>
        <button type="button" className="back-link" onClick={() => navigation.navigate('register')}>
          Đăng ký tài khoản
        </button>
      </div>
    </section>
  )
}
