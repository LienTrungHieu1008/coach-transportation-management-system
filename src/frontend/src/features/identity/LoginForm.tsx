import { useState, type FormEvent } from 'react'
import { login, LoginError, type AccountSession } from '../../shared/api/identity'
import './login.css'

export function LoginForm({ onLogin }: { onLogin: (account: AccountSession) => void }) {
  const [pending, setPending] = useState(false)
  const [error, setError] = useState('')

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (pending) return
    const fields = new FormData(event.currentTarget)
    setPending(true)
    setError('')
    try {
      onLogin(await login(String(fields.get('email')), String(fields.get('password'))))
    } catch (failure) {
      setError(failure instanceof LoginError ? failure.message : 'Không thể kết nối để đăng nhập. Vui lòng thử lại.')
    } finally {
      setPending(false)
    }
  }

  return (
    <section className="login-panel">
      <h1 id="login-heading">Đăng nhập</h1>
      <form aria-labelledby="login-heading" onSubmit={submit}>
        <div className="field">
          <label htmlFor="login-email">Email</label>
          <input id="login-email" name="email" type="email" autoComplete="username" required />
        </div>
        <div className="field">
          <label htmlFor="login-password">Mật khẩu</label>
          <input id="login-password" name="password" type="password" autoComplete="current-password" required />
        </div>
        {error && <p className="form-notice" role="alert">{error}</p>}
        <button className="primary-button" type="submit" disabled={pending}>
          {pending ? 'Đang đăng nhập…' : 'Đăng nhập'}
        </button>
      </form>
    </section>
  )
}
