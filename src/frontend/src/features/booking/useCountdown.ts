import { useEffect, useState } from 'react'
import { remaining } from './bookingApi'

export function useCountdown(snapshot?: { expiresAt: string; serverTime: string }) {
  const expiresAt = snapshot?.expiresAt
  const serverTime = snapshot?.serverTime
  const [tick, setTick] = useState({ expiresAt, serverTime, elapsed: 0 })

  useEffect(() => {
    if (!expiresAt || !serverTime) return
    const start = Date.now()
    const duration = remaining(expiresAt, serverTime)
    function update() {
      const elapsed = Math.max(0, Date.now() - start)
      setTick({ expiresAt, serverTime, elapsed })
      if (elapsed >= duration) window.clearInterval(timer)
    }
    const timer = window.setInterval(update, 1000)
    document.addEventListener('visibilitychange', update)
    return () => {
      window.clearInterval(timer)
      document.removeEventListener('visibilitychange', update)
    }
  }, [expiresAt, serverTime])

  if (!expiresAt || !serverTime) return 0
  const elapsed = tick.expiresAt === expiresAt && tick.serverTime === serverTime ? tick.elapsed : 0
  return Math.max(0, remaining(expiresAt, serverTime) - elapsed)
}
