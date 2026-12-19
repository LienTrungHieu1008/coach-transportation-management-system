import { apiRequest, ApiClientError } from '../../shared/api/httpClient'

type State = 'Pending' | 'Confirmed' | 'Expired' | 'Cancelled'
export type Summary = {
  bookingId: string
  bookingReference: string
  bookingStatus: State
  journey: { routeName: string; fromStopName: string; toStopName: string }
  boardingTime: string
  alightingTime: string
  expiresAt: string
  seatCount: number
  totalAmountVnd: number
  paymentStatus: string | null
}
type Refund = { refundId: string; status: string; requestedAmountVnd: number }
type Review = { reason: string; status: string; affectedAmountVnd: number | null }
export type Detail = {
  booking: Summary
  serverTime: string
  seats: { physicalSeatId: string; label: string; travellerName: string; fareAmountVnd: number
    ticket: { ticketCode: string; status: string; issuedAt: string; checkedInAt: string | null } | null }[]
  refunds: Refund[]
  reconciliation: Review[]
}
export type Page = { items: Summary[]; totalItems: number; serverTime: string }
export type Payment = {
  bookingStatus: State; paymentStatus: string | null; expiresAt: string; serverTime: string
  attempts: { attemptId: string; attemptOrdinal: number; amountVnd: number; status: string }[]
  tickets: { ticketCode: string; status: string }[]
  refunds: Refund[]
  reconciliation: Review[]
}
export type Quote = { eligible: boolean; reasonCodes: string[]; bookingStatus: State
  paidFareAmountVnd: number; refundAmountVnd: number; cancellationChargeVnd: number }

const path = (id: string) => '/bookings/' + encodeURIComponent(id)
export const history = (page: number, status: string, signal: AbortSignal) =>
  apiRequest<Page>('/bookings?' + new URLSearchParams({ page: String(page), size: '20', ...(status ? { status } : {}) }), { signal })
export const detail = (id: string, signal?: AbortSignal) => apiRequest<Detail>(path(id), { signal })
export const payment = (id: string, signal?: AbortSignal) => apiRequest<Payment>(path(id) + '/payment-status', { signal })
export const startPayment = (id: string, key: string, signal: AbortSignal) =>
  apiRequest<{ checkoutUrl: string | null }>(path(id) + '/payment-attempts', {
    method: 'POST', headers: { 'Idempotency-Key': key }, signal,
  })
export const reconcile = (id: string, signal: AbortSignal) =>
  apiRequest<void>(path(id) + '/payment-reconciliation', { method: 'POST', expectEmpty: true, signal })
export const quoteCancellation = (id: string) => apiRequest<Quote>(path(id) + '/cancellation-preview', { method: 'POST' })
export const cancel = (id: string, quote: Quote) => apiRequest(path(id) + '/cancel', {
  method: 'POST',
  body: { confirmed: true, expectedBookingStatus: quote.bookingStatus,
    expectedRefundAmountVnd: quote.refundAmountVnd, expectedCancellationChargeVnd: quote.cancellationChargeVnd },
})

const labels: Record<string, string> = {
  Pending: 'Đang chờ', Confirmed: 'Đã xác nhận', Expired: 'Đã hết hạn', Cancelled: 'Đã hủy',
  Succeeded: 'Đã nhận thanh toán', Failed: 'Thất bại', Unknown: 'Đang xác minh', NotStarted: 'Chưa thanh toán',
  ReviewRequired: 'Cần đối soát', Completed: 'Đã hoàn', Valid: 'Hợp lệ', CheckedIn: 'Đã check-in',
  NotRequired: 'Không cần xử lý', Resolved: 'Đã xử lý',
}
export const label = (status: string | null) => status === null ? 'Chưa thanh toán' : labels[status] ?? 'Đang cập nhật'
export const money = new Intl.NumberFormat('vi-VN', { style: 'currency', currency: 'VND' }).format
export const time = (value: string) => new Intl.DateTimeFormat('vi-VN', {
  dateStyle: 'short', timeStyle: 'short', timeZone: 'Asia/Ho_Chi_Minh',
}).format(new Date(value))
export function message(error: unknown) {
  if (error instanceof ApiClientError) {
    if (error.status === 404) return 'Không thể truy cập đặt chỗ này.'
    if (error.status === 401) return 'Vui lòng đăng nhập lại.'
    if (error.status === 403) return 'Bạn không có quyền thực hiện thao tác này.'
    if (error.body?.code === 'PAYMENT_PENDING') return 'Đã có lượt thanh toán đang được xác minh.'
    if (error.body?.code === 'PAYMENT_ATTEMPTS_EXHAUSTED') return 'Đã hết lượt thanh toán.'
  }
  return 'Thao tác chưa hoàn tất. Vui lòng kiểm tra lại.'
}

export function remaining(expiresAt: string, serverTime: string) {
  return Math.max(0, Date.parse(expiresAt) - Date.parse(serverTime))
}
export function countdown(milliseconds: number) {
  const seconds = Math.ceil(milliseconds / 1000)
  return [Math.floor(seconds / 60), seconds % 60].map(n => String(n).padStart(2, '0')).join(':')
}
export const paymentStorage = 'bus-trip-payment'
export function selectPayment(account: string, id: string) {
  if (recoverPayment(account) !== id) sessionStorage.setItem(paymentStorage, JSON.stringify({ account, id }))
}
export function recoverPayment(account: string): string | null {
  try {
    const value = JSON.parse(sessionStorage.getItem(paymentStorage) ?? 'null')
    return value?.account === account && typeof value.id === 'string' ? value.id : null
  } catch {
    return null
  }
}
