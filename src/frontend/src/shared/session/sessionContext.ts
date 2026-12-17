import { createContext, useContext } from 'react'
import type { LoginCredentials, SessionNotice, SessionStatus, SessionUser, UserRole } from './sessionTypes'

export type SessionContextValue = {
  status: SessionStatus
  user: SessionUser | null
  restoreError: string | null
  notice: SessionNotice | null
  clearNotice: () => void
  setNotice: (notice: SessionNotice | null) => void
  refreshSession: () => Promise<SessionUser | null>
  syncSession: () => Promise<SessionUser | null>
  login: (credentials: LoginCredentials) => Promise<SessionUser>
  logout: () => Promise<void>
  hasRole: (...roles: UserRole[]) => boolean
}

export const SessionContext = createContext<SessionContextValue | null>(null)

export function useSession(): SessionContextValue {
  const ctx = useContext(SessionContext)
  if (!ctx) {
    throw new Error('useSession must be used within a SessionProvider')
  }
  return ctx
}
