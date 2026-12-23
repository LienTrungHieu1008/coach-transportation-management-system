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
      pendingRefundAmountVnd: 200000, completedRefundAmountVnd: 100000, netCollectedAmountVnd: 100000,
    })
    if (path.includes('/routes')) return Response.json([])
    if (path.endsWith('/booking-1')) return Response.json({
      booking, seats: [], reconciliation: [],
      refunds: [
        { status: 'Pending', reason: 'A', requestedAmountVnd: 200000, completedAmountVnd: 0, transactionId: 'tx-1' },
        { status: 'Completed', reason: 'B', requestedAmountVnd: 100000, completedAmountVnd: 100000, transactionId: 'tx-2' },
      ],
      payments: [{
        reference: 'PAY-ONE', status: 'Unknown', attemptAmountVnd: 200000,
        transactionId: null, verifiedAmountVnd: null, paidAt: null, verifiedAt: null,
      }, {
        reference: 'PAY-TWO', status: 'Succeeded', attemptAmountVnd: 200000,
        transactionId: 'tx-1', verifiedAmountVnd: 200000,
        paidAt: '2026-12-17T18:30:00Z', verifiedAt: '2026-12-17T18:35:00Z',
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
  expect(screen.getByText('Giao dịch đã xác minh cần đối soát')).toBeTruthy()
  expect(screen.getByText(/PAY-ONE · Chưa xác định/)).toBeTruthy()
  expect(screen.getByText('Thời điểm thanh toán: Chưa có dữ liệu')).toBeTruthy()
  expect(screen.getByText('Thời điểm hệ thống xác minh: Chưa có dữ liệu')).toBeTruthy()
  expect(screen.getByText(/^Thời điểm thanh toán:.*01:30.*18\/12\/(?:20)?26/)).toBeTruthy()
  expect(screen.getByText(/^Thời điểm hệ thống xác minh:.*01:35.*18\/12\/(?:20)?26/)).toBeTruthy()
  expect(screen.getByText(/^Số tiền yêu cầu hoàn: 200\.000/)).toBeTruthy()
  expect(screen.getByText(/^Số tiền đã hoàn: 0/)).toBeTruthy()
  expect(screen.getByText(/^Số tiền đã hoàn: 100\.000/)).toBeTruthy()
  expect(screen.getByText('Trạng thái: Đã hoàn')).toBeTruthy()
  expect(screen.getByText('Mã giao dịch gốc: tx-1')).toBeTruthy()
  expect(screen.getByText('Mã giao dịch gốc: tx-2')).toBeTruthy()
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
