import { useState, type FormEvent } from 'react'
import { ApiClientError, type ApiFieldError } from '../../shared/api/httpClient'
import { useNavigation } from '../../shared/navigation/navigationContext'
import { authApi } from '../../shared/session/authApi'
import { useSession } from '../../shared/session/sessionContext'
import { JourneyIcon } from '../journey/JourneyIcon'
import { AuthBrandPane } from './AuthBrandPane'

type FieldName = 'fullName' | 'email' | 'phone' | 'password' | 'confirmPassword'
type FieldConfig = {
  name: FieldName
  label: string
  type: 'text' | 'email' | 'tel' | 'password'
  autoComplete: string
  placeholder?: string
}

const namePhoneFields: readonly FieldConfig[] = [
  { name: 'fullName', label: 'Họ và tên', type: 'text', autoComplete: 'name', placeholder: 'Nguyễn Văn An' },
  { name: 'phone', label: 'Số điện thoại', type: 'tel', autoComplete: 'tel', placeholder: '0900 000 001' },
]

const emailField: FieldConfig = {
  name: 'email',
  label: 'Email',
  type: 'email',
  autoComplete: 'email',
  placeholder: 'Ví dụ: passenger@gmail.com',
}

const passwordFields: readonly FieldConfig[] = [
  { name: 'password', label: 'Mật khẩu', type: 'password', autoComplete: 'new-password', placeholder: 'Tối thiểu 8 ký tự' },
  { name: 'confirmPassword', label: 'Xác nhận mật khẩu', type: 'password', autoComplete: 'new-password', placeholder: 'Nhập lại mật khẩu' },
]

export function RegistrationPage() {
  const navigation = useNavigation()
  const { setNotice } = useSession()
  const [submitting, setSubmitting] = useState(false)
  const [showPasswords, setShowPasswords] = useState<Record<'password' | 'confirmPassword', boolean>>({
    password: false,
    confirmPassword: false,
  })
  const [errorMessage, setErrorMessage] = useState<string | null>(null)
  const [fieldErrors, setFieldErrors] = useState<ApiFieldError[]>([])

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    const value = (name: FieldName) => String(data.get(name) ?? '')
    setSubmitting(true)
    setErrorMessage(null)
    setFieldErrors([])
    try {
      await authApi.register({
        fullName: value('fullName').trim(),
        email: value('email').trim(),
        phone: value('phone').trim(),
        password: value('password'),
        confirmPassword: value('confirmPassword'),
      })
      setNotice({ type: 'info', message: 'Đăng ký thành công. Bạn có thể đăng nhập.' })
      navigation.navigate('login', { replace: true })
    } catch (error) {
      if (error instanceof ApiClientError && error.status === 403) {
        setErrorMessage('Yêu cầu đăng ký bị từ chối (lỗi quyền hoặc mã bảo vệ phiên CSRF).')
      } else if (error instanceof ApiClientError && error.body) {
        setErrorMessage(error.body.message)
        setFieldErrors(error.body.fieldErrors)
      } else {
        setErrorMessage('Không thể đăng ký lúc này. Vui lòng thử lại.')
      }
    } finally {
      setSubmitting(false)
    }
  }

  function renderField(field: FieldConfig) {
    const id = `registration-${field.name}`
    const error = fieldErrors.find(item => item.field === field.name)
    const passwordField = field.name === 'password' || field.name === 'confirmPassword' ? field.name : null
    const visible = passwordField ? showPasswords[passwordField] : false
    const input = (
      <input
        id={id}
        name={field.name}
        type={passwordField && visible ? 'text' : field.type}
        autoComplete={field.autoComplete}
        placeholder={field.placeholder}
        required
        disabled={submitting}
        aria-invalid={error ? true : undefined}
        aria-describedby={error ? `${id}-error` : undefined}
      />
    )
    return (
      <div className="field auth-field" key={field.name}>
        <label htmlFor={id}>{field.label}</label>
        {passwordField ? (
          <div className="auth-password-wrap">
            {input}
            <button
              type="button"
              className="auth-password-toggle"
              onClick={() => setShowPasswords(curr => ({ ...curr, [passwordField]: !curr[passwordField] }))}
              aria-label={visible ? `Ẩn ${field.label.toLowerCase()}` : `Hiện ${field.label.toLowerCase()}`}
              aria-pressed={visible}
              disabled={submitting}
            >
              <JourneyIcon name={visible ? 'eyeOff' : 'eye'} />
            </button>
          </div>
        ) : (
          input
        )}
        {error && <p className="field-error" id={`${id}-error`}>{error.message}</p>}
      </div>
    )
  }

  return (
    <section className="page-section auth-page-section wrap">
      <div className="auth-split-card auth-split-card-register">
        <AuthBrandPane />
        <div className="auth-form-pane">
          <div className="auth-form-inner auth-form-inner-wide">
            <div className="auth-form-header">
              <h1>Đăng ký tài khoản BusTrip</h1>
              <span className="auth-logo-badge" aria-hidden="true">
                <JourneyIcon name="bus" />
              </span>
            </div>
            <form className="auth-form" onSubmit={handleSubmit}>
              <div className="auth-field-row">{namePhoneFields.map(renderField)}</div>
              {renderField(emailField)}
              <div className="auth-field-row">{passwordFields.map(renderField)}</div>
              {errorMessage && <p className="form-notice auth-form-notice" role="alert">{errorMessage}</p>}
              <button type="submit" className="auth-submit-btn" disabled={submitting}>
                {submitting ? 'Đang đăng ký…' : 'Đăng ký'}
              </button>
            </form>
            <div className="auth-switch-divider">
              <p className="auth-switch-row">
                <span>Đã có tài khoản?</span>
                <button
                  type="button"
                  className="auth-inline-btn"
                  disabled={submitting}
                  onClick={() => navigation.navigate('login')}
                >
                  Đăng nhập
                </button>
              </p>
            </div>
          </div>
        </div>
      </div>
      <button type="button" className="back-link auth-back-link" disabled={submitting} onClick={() => navigation.navigate('home')}>
        <JourneyIcon name="arrowLeft" className="btn-arrow-left" />
        <span>Quay lại tìm chuyến</span>
      </button>
    </section>
  )
}
