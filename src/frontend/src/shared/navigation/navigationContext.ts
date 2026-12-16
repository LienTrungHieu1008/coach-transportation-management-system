import { createContext, useContext } from 'react'
import type { AppRoute } from './navigationTypes'

export type NavigateOptions = {
  /** Destination to return to after a successful login. */
  returnTo?: AppRoute | null
  /** Replace browser history entry instead of pushing a new one. */
  replace?: boolean
}

export type NavigationContextValue = {
  route: AppRoute
  returnTo: AppRoute | null
  navigate: (next: AppRoute, options?: NavigateOptions) => void
  clearReturnTo: () => void
}

export const NavigationContext = createContext<NavigationContextValue | null>(null)

export function useNavigation(): NavigationContextValue {
  const ctx = useContext(NavigationContext)
  if (!ctx) {
    throw new Error('useNavigation must be used within a NavigationProvider')
  }
  return ctx
}
