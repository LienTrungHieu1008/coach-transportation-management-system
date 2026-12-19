import { ApiClientError } from '../../../shared/api/httpClient'
import type { BookingStatus, TicketStatus, TripStatus } from './staffCheckInApi'
import { existingCheckInTime } from './staffCheckInApi'

export type Tone = 'success' | 'warning' | 'danger' | 'info'
export type Label = { text: string; tone: Tone }

export const ticketLabels: Record<TicketStatus, Label> = {
  Valid: { text: 'Hợp lệ', tone: 'success' },
  CheckedIn: { text: 'Đã check-in', tone: 'info' },
  Cancelled: { text: 'Đã hủy', tone: 'danger' },
}

export const bookingLabels: Record<BookingStatus, Label> = {
  Confirmed: { text: 'Đã xác nhận', tone: 'success' },
  Pending: { text: 'Đang giữ chỗ', tone: 'warning' },
  Expired: { text: 'Hết hạn giữ chỗ', tone: 'danger' },
  Cancelled: { text: 'Đã hủy', tone: 'danger' },
}

export const tripLabels: Record<TripStatus, Label> = {
  Scheduled: { text: 'Chờ khởi hành', tone: 'info' },
  Departed: { text: 'Đã khởi hành', tone: 'info' },
  Completed: { text: 'Đã hoàn thành', tone: 'success' },
  Cancelled: { text: 'Đã hủy', tone: 'danger' },
}

const paymentLabels: Record<string, Label> = {
  Succeeded: { text: 'Đã thanh toán', tone: 'success' },
  Pending: { text: 'Đang chờ thanh toán', tone: 'warning' },
  Unknown: { text: 'Đang xác minh thanh toán', tone: 'warning' },
  Failed: { text: 'Thanh toán thất bại', tone: 'danger' },
  Cancelled: { text: 'Lượt thanh toán đã hủy', tone: 'danger' },
}

export function paymentLabel(status: string | null): Label {
  if (status === null) return { text: 'Chưa có giao dịch', tone: 'info' }
  return paymentLabels[status] ?? { text: 'Trạng thái thanh toán khác', tone: 'warning' }
}

const vnDateTime = new Intl.DateTimeFormat('vi-VN', {
  timeZone: 'Asia/Ho_Chi_Minh', hour: '2-digit', minute: '2-digit', day: '2-digit', month: '2-digit', year: 'numeric',
  hourCycle: 'h23',
})
const vnTime = new Intl.DateTimeFormat('vi-VN', {
  timeZone: 'Asia/Ho_Chi_Minh', hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23',
})

/** "07:15 19/12/2026" in Vietnam time. */
export function formatDateTime(instant: string): string {
  const parts = vnDateTime.formatToParts(new Date(instant))
  const part = (type: Intl.DateTimeFormatPartTypes) => parts.find(item => item.type === type)?.value ?? ''
  return `${part('hour')}:${part('minute')} ${part('day')}/${part('month')}/${part('year')}`
}

export function formatTime(instant: string): string {
  return vnTime.format(new Date(instant))
}

export type Problem = {
  title: string
  detail: string
  tone: 'danger' | 'warning'
  /** 401/403: the page clears lookup data (BR-S02-03) and stops further calls. */
  access?: 401 | 403
}

const sessionExpired: Problem = {
  title: 'Phiên Staff đã hết hạn',
  detail: 'Đăng nhập lại bằng tài khoản Staff để tiếp tục. Dữ liệu tra cứu đã được xóa khỏi màn hình.',
  tone: 'warning',
  access: 401,
}
const notStaff: Problem = {
  title: 'Tài khoản không có quyền Staff',
  detail: 'Chỉ tài khoản Staff mới được tra cứu và check-in. Không có dữ liệu nào được hiển thị.',
  tone: 'danger',
  access: 403,
}

/** S02 lookup errors (contract 3.1). */
export function lookupProblem(error: unknown): Problem {
  if (error instanceof ApiClientError) {
    if (error.status === 401) return sessionExpired
    if (error.status === 403) return notStaff
    if (error.status === 400) return { title: 'Thông tin tra cứu chưa hợp lệ', detail: error.body?.fieldErrors[0]?.message
      ?? 'Kiểm tra lại mã Booking, mã vé hoặc số điện thoại.', tone: 'warning' }
    if (error.kind === 'invalid_response') return { title: 'Dữ liệu trả về không hợp lệ',
      detail: 'Không hiển thị kết quả để tránh thông tin sai. Hãy thử lại.', tone: 'danger' }
  }
  return { title: 'Chưa thể tra cứu', detail: 'Không đọc được dữ liệu Booking/vé. Hãy thử lại sau ít phút.', tone: 'danger' }
}

/**
 * C01/S03 errors (contract 3.4). `saving` marks the confirm step: a lost or unreadable response there means the
 * outcome is unknown, so the message never claims the Ticket stayed unchanged.
 */
export function checkInProblem(error: unknown, saving = false): Problem {
  if (!(error instanceof ApiClientError)) {
    return { title: 'Chưa thể kiểm tra vé', detail: error instanceof Error ? error.message : 'Hãy thử lại.', tone: 'warning' }
  }
  if (error.status === 401) return { ...sessionExpired, detail: saving
    ? 'Vé chưa được check-in. Đăng nhập lại bằng tài khoản Staff rồi kiểm tra vé lại.'
    : sessionExpired.detail }
  if (error.status === 403 && error.kind !== 'csrf') return notStaff
  switch (error.body?.code) {
    case 'TICKET_NOT_FOUND':
      return { title: 'Không tìm thấy vé', detail: 'Không có vé hoặc Booking nào với mã đã nhập. Kiểm tra lại mã.', tone: 'danger' }
    case 'WRONG_TRIP':
      return { title: 'Vé không thuộc chuyến đã chọn', detail: 'Kiểm tra lại chuyến đang soát hoặc mã vé của hành khách.', tone: 'danger' }
    case 'ALREADY_CHECKED_IN': {
      const at = existingCheckInTime(error)
      return { title: 'Vé đã được check-in', detail: at
        ? `Vé này đã check-in lúc ${formatDateTime(at)}. Không ghi nhận lần thứ hai.`
        : 'Vé này đã check-in trước đó. Không ghi nhận lần thứ hai.', tone: 'warning' }
    }
    case 'TICKET_NOT_VALID':
      return { title: 'Vé đã bị hủy', detail: 'Vé không còn hiệu lực nên không thể check-in.', tone: 'danger' }
    case 'BOOKING_NOT_CONFIRMED':
      return { title: 'Booking chưa được xác nhận', detail: 'Chỉ check-in vé của Booking đã xác nhận. Thanh toán thành công thôi là chưa đủ.', tone: 'danger' }
    case 'TRIP_NOT_ACTIVE':
      return { title: 'Chuyến không còn hoạt động', detail: 'Chuyến đã hủy hoặc đã hoàn thành nên không thể check-in.', tone: 'danger' }
    case 'FIRST_STOP_AFTER_DEPARTURE':
      return { title: 'Chuyến đã rời điểm đầu', detail: 'Chuyến đã khởi hành nên không thể check-in vé lên ở điểm đầu tuyến. Vé lên ở điểm giữa vẫn check-in được.', tone: 'danger' }
    case 'BOARDING_STOP_MISMATCH':
      return { title: 'Điểm lên đã thay đổi', detail: 'Điểm lên vừa xem không còn khớp với vé. Kiểm tra vé lại trước khi xác nhận.', tone: 'warning' }
    case 'INVALID_REQUEST':
      return { title: 'Thông tin chưa hợp lệ', detail: error.body.fieldErrors[0]?.message ?? 'Kiểm tra lại mã chuyến và mã vé.', tone: 'warning' }
    case 'CHECK_IN_UNAVAILABLE':
      // The backend rolls the whole check-in back before answering 503 (contract 3.4, A6).
      return { title: saving ? 'Chưa lưu được check-in' : 'Chưa thể kiểm tra vé', detail: saving
        ? 'Hệ thống chưa lưu được. Vé chưa được check-in; hãy thử lại sau ít phút.'
        : 'Không đọc được dữ liệu vé. Hãy thử lại sau ít phút.', tone: 'danger' }
  }
  if (saving && (error.kind === 'network' || error.kind === 'invalid_response' || error.status >= 500)) {
    return { title: 'Chưa xác nhận được kết quả lưu', detail: 'Không rõ check-in đã được lưu hay chưa. Bấm "Kiểm tra vé" để xem trạng thái hiện tại trước khi thao tác tiếp.', tone: 'warning' }
  }
  if (error.kind === 'csrf') return { title: 'Mã bảo vệ phiên không hợp lệ', detail: 'Tải lại trang rồi thử lại. Vé chưa được check-in.', tone: 'warning' }
  return { title: saving ? 'Chưa lưu được check-in' : 'Chưa thể kiểm tra vé', detail: saving
    ? 'Vé chưa được check-in. Hãy thử lại sau ít phút.'
    : 'Không đọc được dữ liệu vé. Hãy thử lại sau ít phút.', tone: 'danger' }
}
