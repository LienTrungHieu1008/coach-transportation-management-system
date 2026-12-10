import { ApiClientError, apiRequest } from '../api/httpClient'
import type {
  BookingConfirmRequest,
  BookingConfirmResponse,
  BookingPreviewRequest,
  BookingPreviewResponse,
  HoldErrorCategory,
} from './bookingHandoffTypes'

function isObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

function isNonEmptyString(value: unknown): value is string {
  return typeof value === 'string' && value.trim().length > 0
}

function isInteger(value: unknown): value is number {
  return typeof value === 'number' && Number.isInteger(value) && value >= 0
}

function isBookingPreviewResponse(value: unknown): value is BookingPreviewResponse {
  if (!isObject(value)) return false
  return (
    isNonEmptyString(value.tripId) &&
    isNonEmptyString(value.fromStopId) &&
    isNonEmptyString(value.toStopId) &&
    isNonEmptyString(value.boardingTime) &&
    isNonEmptyString(value.alightingTime) &&
    isNonEmptyString(value.contactFullName) &&
    (value.contactEmail === null || typeof value.contactEmail === 'string') &&
    (value.contactPhone === null || typeof value.contactPhone === 'string') &&
    isInteger(value.totalAmountVnd) &&
    isNonEmptyString(value.serverTime) &&
    Array.isArray(value.seats) &&
    value.seats.length > 0 &&
    value.seats.every(
      seat =>
        isObject(seat) &&
        isNonEmptyString(seat.physicalSeatId) &&
        isNonEmptyString(seat.label) &&
        isNonEmptyString(seat.travellerName) &&
        isInteger(seat.fareAmountVnd),
    )
  )
}

function isBookingConfirmResponse(value: unknown): value is BookingConfirmResponse {
  if (!isObject(value)) return false
  return (
    isNonEmptyString(value.bookingId) &&
    isNonEmptyString(value.bookingReference) &&
    ['Pending', 'Confirmed', 'Expired', 'Cancelled'].includes(String(value.status)) &&
    isInteger(value.totalAmountVnd) &&
    isNonEmptyString(value.serverTime) &&
    isNonEmptyString(value.expiresAt)
  )
}

export function classifyHoldError(error: unknown): {
  category: HoldErrorCategory
  title: string
  message: string
} {
  if (!(error instanceof ApiClientError)) {
    return {
      category: 'unknown',
      title: 'Không thể xử lý giữ ghế',
      message: 'Có lỗi kết nối xảy ra. Vui lòng thử lại.',
    }
  }

  const code = error.body?.code?.toUpperCase() ?? ''

  if (error.status === 401) {
    return {
      category: 'unauthenticated',
      title: 'Phiên đăng nhập đã hết hạn',
      message: 'Vui lòng đăng nhập lại bằng tài khoản hành khách. Ghế bạn đã chọn vẫn được giữ lại.',
    }
  }

  if (error.status === 403) {
    if (code === 'ACCOUNT_DISABLED') {
      return {
        category: 'forbidden',
        title: 'Tài khoản không thể đặt vé',
        message: 'Tài khoản đã bị vô hiệu hóa. Vui lòng liên hệ người quản trị.',
      }
    }
    if (error.kind === 'csrf' || code.includes('CSRF')) {
      return {
        category: 'csrf',
        title: 'Mã bảo vệ phiên không hợp lệ',
        message: 'Phiên làm việc vừa thay đổi. Hãy thử gửi lại yêu cầu.',
      }
    }
    return {
      category: 'forbidden',
      title: 'Không có quyền giữ ghế',
      message: 'Chỉ tài khoản Hành khách mới được phép tạo giữ ghế.',
    }
  }

  if (error.status === 409) {
    if (code === 'IDEMPOTENCY_CONFLICT') {
      return {
        category: 'idempotency_conflict',
        title: 'Lần xác nhận không khớp',
        message: 'Lần xác nhận đã được dùng với nội dung khác. Hãy kiểm tra lại thông tin đặt chỗ.',
      }
    }
    if (code === 'PRICE_CHANGED') {
      return {
        category: 'price_changed',
        title: 'Giá vé vừa thay đổi',
        message: 'Hệ thống cập nhật giá mới cho chặng này. Hãy xem lại giá trước khi xác nhận giữ ghế.',
      }
    }
    if (code === 'SEAT_CONFLICT') {
      return {
        category: 'seat_conflict',
        title: 'Ghế bạn chọn vừa có người giữ',
        message: 'Ít nhất một ghế không còn khả dụng. Hãy quay lại sơ đồ ghế để cập nhật và chọn lại.',
      }
    }
    return {
      category: 'trip_not_bookable',
      title: 'Chuyến không còn mở bán',
      message: 'Chuyến xe đã đóng bán hoặc không đủ điều kiện giữ ghế.',
    }
  }

  if (error.status === 400 || error.status === 422) {
    return {
      category: 'validation',
      title: 'Thông tin giữ ghế chưa hợp lệ',
      message:
        error.body?.fieldErrors?.length
          ? error.body.fieldErrors.map(f => f.message).join(' ')
          : 'Vui lòng kiểm tra lại số lượng ghế (1–6 ghế) và tên hành khách cho từng ghế.',
    }
  }

  if (error.status === 503 || error.status === 0) {
    return {
      category: 'unavailable',
      title: 'Dịch vụ tạm gián đoạn',
      message: 'Chưa thể xác minh giữ ghế lúc này. Vui lòng thử lại sau ít phút.',
    }
  }

  return {
    category: 'unknown',
    title: 'Không thể giữ ghế',
    message: error.body?.message || 'Đã có lỗi xảy ra khi giữ ghế. Vui lòng thử lại.',
  }
}

export const bookingHandoffApi = {
  async previewBooking(
    request: BookingPreviewRequest,
    signal?: AbortSignal,
  ): Promise<BookingPreviewResponse> {
    return apiRequest<BookingPreviewResponse>('/bookings/preview', {
      method: 'POST',
      body: request,
      signal,
      guard: isBookingPreviewResponse,
    })
  },

  async confirmBooking(
    request: BookingConfirmRequest,
    key: string,
    signal?: AbortSignal,
  ): Promise<BookingConfirmResponse> {
    return apiRequest<BookingConfirmResponse>('/bookings', {
      method: 'POST',
      headers: { 'Idempotency-Key': key },
      body: request,
      signal,
      guard: isBookingConfirmResponse,
    })
  },
}
