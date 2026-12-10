import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react'
import { NavigationContext, type NavigateOptions, type NavigationContextValue } from './navigationContext'
import { APP_ROUTES, routeFromHash, type AppRoute } from './navigationTypes'

type NavigationProviderProps = {
  children: ReactNode
  initialRoute?: AppRoute
  syncHash?: boolean
}

export function NavigationProvider({
  children,
  initialRoute,
  syncHash = true,
}: NavigationProviderProps) {
  const [route, setRoute] = useState<AppRoute>(() => {
    if (initialRoute) return initialRoute
    if (syncHash && typeof window !== 'undefined' && window.location.hash) {
      return routeFromHash(window.location.hash)
    }
    return 'home'
  })
  const [returnTo, setReturnTo] = useState<AppRoute | null>(null)

  useEffect(() => {
    if (!syncHash || typeof window === 'undefined') return
    const handleLocationChange = () => {
      setRoute(routeFromHash(window.location.hash))
    }
    window.addEventListener('hashchange', handleLocationChange)
    window.addEventListener('popstate', handleLocationChange)
    return () => {
      window.removeEventListener('hashchange', handleLocationChange)
      window.removeEventListener('popstate', handleLocationChange)
    }
  }, [syncHash])

  const navigate = useCallback(
    (next: AppRoute, options?: NavigateOptions) => {
      if (options && 'returnTo' in options) {
        setReturnTo(options.returnTo ?? null)
      }
      setRoute(next)
      if (syncHash && typeof window !== 'undefined') {
        const targetHash = APP_ROUTES[next].hash
        if (window.location.hash !== targetHash) {
          if (options?.replace) {
            window.history.replaceState(null, '', targetHash)
          } else {
            window.history.pushState(null, '', targetHash)
          }
        }
      }
    },
    [syncHash],
  )

  const clearReturnTo = useCallback(() => setReturnTo(null), [])

  const value = useMemo<NavigationContextValue>(
    () => ({ route, returnTo, navigate, clearReturnTo }),
    [route, returnTo, navigate, clearReturnTo],
  )

  return <NavigationContext.Provider value={value}>{children}</NavigationContext.Provider>
}
