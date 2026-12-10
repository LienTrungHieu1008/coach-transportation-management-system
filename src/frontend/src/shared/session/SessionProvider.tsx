import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react'
import { advanceSessionEpoch, isAbortError, subscribeUnauthorized } from '../api/httpClient'
import { authApi } from './authApi'
import { SessionContext, type SessionContextValue } from './sessionContext'
import { emitSessionLifecycle } from './sessionEvents'
import type { LoginCredentials, SessionNotice, SessionStatus, SessionUser, UserRole } from './sessionTypes'

type SessionProviderProps = {
  children: ReactNode
  /** Optional initial user for isolated tests or server-bootstrapped shells. */
  initialUser?: SessionUser | null
  /** Skip automatic GET /api/v1/auth/session on mount when initialUser is supplied explicitly. */
  skipInitialRestore?: boolean
}

export function SessionProvider({
  children,
  initialUser,
  skipInitialRestore = false,
}: SessionProviderProps) {
  const [status, setStatus] = useState<SessionStatus>(() => {
    if (skipInitialRestore) return initialUser ? 'authenticated' : 'anonymous'
    return 'loading'
  })
  const [user, setUser] = useState<SessionUser | null>(() => (skipInitialRestore ? initialUser ?? null : null))
  const [restoreError, setRestoreError] = useState<string | null>(null)
  const [notice, setNotice] = useState<SessionNotice | null>(null)

  const refreshSession = useCallback(async (signal?: AbortSignal): Promise<SessionUser | null> => {
    setStatus('loading')
    setRestoreError(null)
    try {
      const restored = await authApi.getSession(signal)
      if (restored) {
        setUser(restored)
        setStatus('authenticated')
        emitSessionLifecycle({ type: 'authenticated', accountId: restored.accountId })
        return restored
      }
      setUser(null)
      setStatus('anonymous')
      return null
    } catch (error) {
      if (isAbortError(error)) return null
      setUser(null)
      setStatus('error')
      setRestoreError(
        error instanceof Error
          ? error.message
          : 'Không thể kiểm tra phiên đăng nhập. Vui lòng thử lại.',
      )
      return null
    }
  }, [])

  useEffect(() => {
    if (skipInitialRestore) return
    const controller = new AbortController()
    let active = true
    authApi
      .getSession(controller.signal)
      .then(restored => {
        if (!active) return
        setRestoreError(null)
        if (restored) {
          setUser(restored)
          setStatus('authenticated')
          emitSessionLifecycle({ type: 'authenticated', accountId: restored.accountId })
        } else {
          setUser(null)
          setStatus('anonymous')
        }
      })
      .catch(error => {
        if (!active || isAbortError(error)) return
        setUser(null)
        setStatus('error')
        setRestoreError(
          error instanceof Error
            ? error.message
            : 'Không thể kiểm tra phiên đăng nhập. Vui lòng thử lại.',
        )
      })
    return () => {
      active = false
      controller.abort()
    }
  }, [skipInitialRestore])

  useEffect(() => {
    return subscribeUnauthorized(() => {
      setUser(current => {
        if (current) {
          emitSessionLifecycle({ type: 'expired' })
          setNotice({
            type: 'expired',
            message: 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại để tiếp tục.',
          })
        }
        return null
      })
      setStatus('anonymous')
    })
  }, [])

  const login = useCallback(async (credentials: LoginCredentials): Promise<SessionUser> => {
    const authenticated = await authApi.login(credentials)
    advanceSessionEpoch()
    setUser(authenticated)
    setStatus('authenticated')
    setRestoreError(null)
    setNotice(null)
    emitSessionLifecycle({ type: 'authenticated', accountId: authenticated.accountId })
    return authenticated
  }, [])

  const logout = useCallback(async (): Promise<void> => {
    await authApi.logout()
    advanceSessionEpoch()
    setUser(null)
    setStatus('anonymous')
    setRestoreError(null)
    emitSessionLifecycle({ type: 'logout' })
    setNotice({
      type: 'logged_out',
      message: 'Bạn đã đăng xuất khỏi hệ thống.',
    })
  }, [])

  const clearNotice = useCallback(() => setNotice(null), [])

  const hasRole = useCallback(
    (...roles: UserRole[]) => (user ? roles.includes(user.role) : false),
    [user],
  )

  const value = useMemo<SessionContextValue>(
    () => ({
      status,
      user,
      restoreError,
      notice,
      clearNotice,
      setNotice,
      refreshSession: () => refreshSession(),
      login,
      logout,
      hasRole,
    }),
    [status, user, restoreError, notice, clearNotice, refreshSession, login, logout, hasRole],
  )

  return <SessionContext.Provider value={value}>{children}</SessionContext.Provider>
}
