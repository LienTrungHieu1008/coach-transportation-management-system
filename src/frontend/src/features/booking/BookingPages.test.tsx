import { fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import App from '../../App'
import { response } from '../../test/journeyFixtures'
import { selectPayment } from './bookingApi'

const accountId = '00000000-0000-0000-0000-000000000101'
const bookingId = '00000000-0000-0000-0000-000000000999'
const serverTime = '2026-12-19T01:00:00Z'
const summary = {
  bookingId, bookingReference: 'BK-DEMO', bookingStatus: 'Expired',
  journey: { routeName: 'Hà Nội – Hải Phòng', fromStopName: 'Hà Nội', toStopName: 'Hải Phòng' },
  boardingTime: serverTime, alightingTime: serverTime, expiresAt: serverTime,
  seatCount: 1, totalAmountVnd: 100000, paymentStatus: 'Succeeded',
}

afterEach(() => {
  vi.unstubAllGlobals()
  sessionStorage.clear()
  window.history.replaceState(null, '', '#home')
})

function mockApi() {
  const fetcher = vi.fn(async (input: string) => {
    const url = new URL(input, window.location.origin)
    if (url.pathname === '/api/v1/auth/session') return response({ accountId, fullName: 'Nguyễn Văn A', role: 'PASSENGER' })
    if (url.pathname.endsWith('/payment-status')) return response({
      ...summary, serverTime, attempts: [], tickets: [], refunds: [],
      reconciliation: [{ reason: 'LATE', status: 'ReviewRequired', affectedAmountVnd: 100000 }],
    })
    if (url.pathname.endsWith(bookingId)) return response({
      booking: summary, serverTime, seats: [], refunds: [], reconciliation: [],
    })
    if (url.pathname.endsWith('/bookings')) return response({ items: [summary], serverTime, totalItems: 1 })
    return response({ items: [], serverTime })
  })
  vi.stubGlobal('fetch', fetcher)
  return fetcher
}

it('filters owned history through the API and opens the matching detail', async () => {
  window.history.replaceState(null, '', '#my-bookings')
  const fetcher = mockApi()
  render(<App />)
  fireEvent.click(await screen.findByRole('button', { name: 'Đã hủy / Hết hạn' }))
  fireEvent.click(await screen.findByRole('button', { name: 'Xem chi tiết BK-DEMO' }))
  expect(await screen.findByRole('heading', { name: 'Vé điện tử' })).toBeTruthy()
  expect(fetcher.mock.calls.map(([url]) => url)).toContain('/api/v1/bookings?page=0&size=20&status=Closed')
})

it('reads the saved booking on return and shows late money without a valid ticket', async () => {
  window.history.replaceState(null, '', '?vnp_ResponseCode=00#payment')
  selectPayment(accountId, bookingId)
  mockApi()
  render(<App />)
  expect(await screen.findByText(/Đối soát · Cần đối soát/)).toBeTruthy()
  expect(screen.queryByRole('heading', { name: 'Vé đã phát hành' })).toBeNull()
  expect(screen.queryByRole('button', { name: 'Thanh toán qua VNPay' })).toBeNull()
  window.history.replaceState(null, '', '/')
})
