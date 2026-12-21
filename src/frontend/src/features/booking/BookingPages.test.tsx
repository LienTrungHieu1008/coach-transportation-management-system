import { fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import App from '../../App'
import { response } from '../../test/journeyFixtures'
import { attemptKey, checkoutState, returnKey, selectPayment, type Payment } from './bookingApi'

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

function mockApi(booking = summary, attempts: Payment['attempts'] = []) {
  const fetcher = vi.fn(async (input: string) => {
    const url = new URL(input, window.location.origin)
    if (url.pathname === '/api/v1/auth/session') return response({ accountId, fullName: 'Nguyễn Văn A', role: 'PASSENGER' })
    if (url.pathname.endsWith('/payment-status')) return response({
      ...booking, serverTime, attempts, tickets: [], refunds: [],
      reconciliation: attempts.length ? [] : [{ reason: 'LATE', status: 'ReviewRequired', affectedAmountVnd: 100000 }],
    })
    if (url.pathname.endsWith('/payments/REF121/booking')) return response({ bookingId })
    if (url.pathname.endsWith(bookingId)) return response({
      booking, contactPhone: '0900000012', serverTime, seats: [], refunds: [], reconciliation: [],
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

it('resolves a returned reference without using the last selected order', async () => {
  window.history.replaceState(null, '', '/?paymentRef=REF121#my-bookings')
  selectPayment(accountId, 'another-order')
  const fetcher = mockApi()
  render(<App />)
  expect(await screen.findByText(/0900000012/)).toBeTruthy()
  expect(screen.getByRole('button', { name: 'Chọn chuyến khác' })).toBeTruthy()
  expect(screen.queryByRole('button', { name: 'Tiếp tục thanh toán' })).toBeNull()
  expect(fetcher.mock.calls.map(([url]) => url)).toContain('/api/v1/bookings/' + bookingId)
  expect(location.search).toBe('')
})

it('resumes the same pending attempt after VNPay Return in the same tab', async () => {
  window.history.replaceState(null, '', '/?paymentRef=REF121#my-bookings')
  sessionStorage.setItem(attemptKey(accountId, bookingId), 'saved-key')
  sessionStorage.setItem(returnKey(accountId, 'REF121'), bookingId)
  mockApi({
    ...summary, bookingStatus: 'Pending', paymentStatus: 'Pending', expiresAt: '2026-12-19T01:10:00Z',
  }, [{ reference: 'REF121', attemptId: 'a', attemptOrdinal: 1, amountVnd: 100000, status: 'Pending' }])
  render(<App />)
  fireEvent.click(await screen.findByRole('button', { name: 'Tiếp tục thanh toán' }))
  expect(await screen.findByRole('button', { name: 'Tiếp tục lượt thanh toán' })).toBeTruthy()
  expect(screen.getByText('VNPay Sandbox')).toBeTruthy()
  expect(sessionStorage.getItem(attemptKey(accountId, bookingId))).toBe('saved-key')
})

it('only offers the saved pending attempt while the hold is valid', () => {
  const result: Payment = {
    ...summary, bookingStatus: 'Pending', paymentStatus: 'Pending', serverTime,
    attempts: [{ reference: 'R1', attemptId: 'a', attemptOrdinal: 1, amountVnd: 100000, status: 'Pending' }],
    refunds: [], reconciliation: [], tickets: [],
  }
  sessionStorage.setItem(attemptKey(accountId, bookingId), 'key')
  expect(checkoutState(result, accountId, bookingId, 5000).payable).toBeFalsy()
  sessionStorage.setItem(returnKey(accountId, 'R1'), bookingId)
  expect(checkoutState(result, accountId, bookingId, 5000).payable).toBeTruthy()
  expect(checkoutState(result, accountId, bookingId, 0).payable).toBeFalsy()
  expect(checkoutState({ ...result, paymentStatus: 'Unknown' }, accountId, bookingId, 5000).payable).toBeFalsy()
})
