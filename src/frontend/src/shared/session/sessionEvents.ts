export type SessionLifecycleEvent =
  | { type: 'authenticated'; accountId: string }
  | { type: 'logout' }
  | { type: 'expired' }

type SessionLifecycleListener = (event: SessionLifecycleEvent) => void

const listeners = new Set<SessionLifecycleListener>()

export function subscribeSessionLifecycle(listener: SessionLifecycleListener): () => void {
  listeners.add(listener)
  return () => {
    listeners.delete(listener)
  }
}

export function emitSessionLifecycle(event: SessionLifecycleEvent): void {
  for (const listener of listeners) {
    listener(event)
  }
}
