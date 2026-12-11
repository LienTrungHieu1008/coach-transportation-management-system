import { useState, type FormEvent } from 'react'
import { ApiClientError, type ApiFieldError } from '../../shared/api/httpClient'
import { useNavigation } from '../../shared/navigation/navigationContext'
import { authApi } from '../../shared/session/authApi'
import { useSession } from '../../shared/session/sessionContext'

const fields = [
  { name: 'fullName', label: 'Họ và tên', type: 'text', autoComplete: 'name' },
  { name: 'email', label: 'Email', type: 'email', autoComplete: 'email' },
  { name: 'phone', label: 'Số điện thoại', type: 'tel', autoComplete: 'tel' },
  { name: 'password', label: 'Mật khẩu', type: 'password', autoComplete: 'new-password' },
  { name: 'confirmPassword', label: 'Xác nhận mật khẩu', type: 'password', autoComplete: 'new-password' },
] as const

export function RegistrationPage() {
  const navigation = useNavigation()
  const { setNotice } = useSession()
  const [submitting, setSubmitting] = useState(false)
  const [errorMessage, setErrorMessage] = useState<string | null>(null)
  const [fieldErrors, setFieldErrors] = useState<ApiFieldError[]>([])

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    const value = (name: typeof fields[number]['name']) => String(data.get(name) ?? '')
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

  return (
    <section className="page-section">
      <div className="panel handoff-card">
        <h1>Đăng ký tài khoản hành khách</h1>
        <form className="handoff-form" onSubmit={handleSubmit}>
          {fields.map(field => {
            const id = `registration-${field.name}`
            const error = fieldErrors.find(item => item.field === field.name)
            return (
              <div className="field" key={field.name}>
                <label htmlFor={id}>{field.label}</label>
                <input
                  id={id}
                  name={field.name}
                  type={field.type}
                  autoComplete={field.autoComplete}
                  required
                  disabled={submitting}
                  aria-invalid={error ? true : undefined}
                  aria-describedby={error ? `${id}-error` : undefined}
                />
                {error && <p className="field-error" id={`${id}-error`}>{error.message}</p>}
              </div>
            )
          })}
          {errorMessage && <p className="form-notice" role="alert">{errorMessage}</p>}
          <button type="submit" className="primary-button" disabled={submitting}>
            {submitting ? 'Đang đăng ký…' : 'Đăng ký'}
          </button>
        </form>
        <button type="button" className="back-link" disabled={submitting} onClick={() => navigation.navigate('login')}>
          Quay lại đăng nhập
        </button>
      </div>
    </section>
  )
}
