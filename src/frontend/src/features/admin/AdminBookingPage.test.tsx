import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { expect, it, vi } from 'vitest'
import { AdminBookingPage } from './AdminBookingPage'

it('filters bookings, opens the selected detail and returns to the filtered list', async () => {
  const booking = {
    bookingId: 'booking-1', reference: 'BK-ONE', status: 'Confirmed', tripId: 'trip-1',
    routeName: 'Tuyến mẫu', fromStopName: 'Điểm đầu', toStopName: 'Điểm cuối',
    contactName: 'Người liên hệ', contactEmail: 'contact@example.test',
    contactPhone: null, totalAmountVnd: 200000,
  }
  const fetcher = vi.fn(async (path: string) => {
    if (path.includes('/overview')) return Response.json({
      bookingCount: 1, ticketCounts: { valid: 1, checkedIn: 0, cancelled: 0 },
      verifiedPaymentAmountVnd: 200000, transactionsRequiringReconciliation: 0,
    })
    if (path.includes('/routes')) return Response.json([])
    if (path.endsWith('/booking-1')) return Response.json({
      booking, seats: [], reconciliation: [], refunds: [],
      payments: [{
        reference: 'PAY-ONE', status: 'Unknown', attemptAmountVnd: 200000,
        transactionId: null, verifiedAmountVnd: null, verifiedAt: null,
      }],
    })
    return Response.json({ items: [booking], hasNext: false })
  })
  vi.stubGlobal('fetch', fetcher)
  render(<AdminBookingPage />)

  fireEvent.change(screen.getByLabelText('Mã đặt chỗ'), { target: { value: 'BK-ONE' } })
  fireEvent.change(screen.getByLabelText('Trạng thái lần thanh toán'), { target: { value: 'Unknown' } })
  fireEvent.click(screen.getByRole('button', { name: 'Tìm đặt chỗ' }))
  fireEvent.click(await screen.findByRole('button', { name: 'Xem BK-ONE' }))
  expect(await screen.findByText(/contact@example.test/)).toBeTruthy()
  expect(screen.getByText(/PAY-ONE · Chưa xác định/)).toBeTruthy()
  expect(fetcher.mock.calls.some(([path]) =>
    path.includes('reference=BK-ONE') && path.includes('paymentStatus=Unknown') && path.includes('page=0'))).toBe(true)
  expect(fetcher.mock.calls.some(([path]) => path.endsWith('/booking-1'))).toBe(true)

  fireEvent.click(screen.getByRole('button', { name: 'Về danh sách' }))
  expect((screen.getByLabelText('Mã đặt chỗ') as HTMLInputElement).value).toBe('BK-ONE')
})

it('shows the A04 service error when the booking API returns 503', async () => {
  const message = 'Chưa thể tải dữ liệu đặt chỗ.'
  vi.stubGlobal('fetch', vi.fn(async (path: string) => path.includes('/routes')
    ? Response.json([])
    : Response.json({ code: 'BOOKING_OVERVIEW_UNAVAILABLE', message, fieldErrors: [] }, { status: 503 })))
  render(<AdminBookingPage />)

  await waitFor(() => {
    const alerts = screen.getAllByRole('alert')
    expect(alerts.map(alert => alert.textContent)).toEqual([message, message])
  })
  expect(screen.queryByText('Không có đặt chỗ phù hợp.')).toBeNull()
})
