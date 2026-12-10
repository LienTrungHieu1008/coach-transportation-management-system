import { act, fireEvent, render, screen } from '@testing-library/react'
import { beforeEach, describe, expect, it } from 'vitest'
import { NavigationProvider } from './NavigationProvider'
import { useNavigation } from './navigationContext'

function NavProbe() {
  const nav = useNavigation()
  return (
    <div>
      <span data-testid="route">{nav.route}</span>
      <button type="button" onClick={() => nav.navigate('login')}>
        Go Login
      </button>
      <button type="button" onClick={() => nav.navigate('my-bookings')}>
        Go Bookings
      </button>
    </div>
  )
}

describe('NavigationProvider browser history sync', () => {
  beforeEach(() => {
    window.history.replaceState(null, '', '#home')
  })

  it('syncs React route on popstate (browser Back/Forward)', () => {
    render(
      <NavigationProvider>
        <NavProbe />
      </NavigationProvider>,
    )

    expect(screen.getByTestId('route').textContent).toBe('home')

    fireEvent.click(screen.getByRole('button', { name: 'Go Login' }))
    expect(screen.getByTestId('route').textContent).toBe('login')
    expect(window.location.hash).toBe('#login')

    fireEvent.click(screen.getByRole('button', { name: 'Go Bookings' }))
    expect(screen.getByTestId('route').textContent).toBe('my-bookings')
    expect(window.location.hash).toBe('#my-bookings')

    // Simulate browser Back updating the hash and firing popstate without hashchange.
    act(() => {
      window.history.replaceState(null, '', '#login')
      window.dispatchEvent(new PopStateEvent('popstate'))
    })
    expect(screen.getByTestId('route').textContent).toBe('login')
  })
})
