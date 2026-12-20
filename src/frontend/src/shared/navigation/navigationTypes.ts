import type { UserRole } from '../session/sessionTypes'

export type AppRoute =
  | 'home'
  | 'results'
  | 'details'
  | 'seats'
  | 'login'
  | 'register'
  | 'booking-hold'
  | 'my-bookings'
  | 'payment'
  | 'staff-departures'
  | 'staff-checkin'
  | 'staff-trip-status'
  | 'admin-dashboard'
  | 'admin-vehicles'
  | 'admin-routes'
  | 'admin-bookings'
  | 'ai-assistant'
  | 'profile'

export type RouteMeta = {
  id: AppRoute
  hash: string
  label: string
  access: 'public' | 'authenticated'
  allowedRoles?: readonly UserRole[]
  ownerNote: string
}

export const APP_ROUTES: Record<AppRoute, RouteMeta> = {
  home: {
    id: 'home',
    hash: '#home',
    label: 'Tìm chuyến',
    access: 'public',
    ownerNote: 'P04 — Tra cứu chuyến công khai',
  },
  results: {
    id: 'results',
    hash: '#results',
    label: 'Kết quả tìm chuyến',
    access: 'public',
    ownerNote: 'P04 — Danh sách chuyến công khai',
  },
  details: {
    id: 'details',
    hash: '#details',
    label: 'Chi tiết chuyến',
    access: 'public',
    ownerNote: 'P05 — Chi tiết chuyến công khai',
  },
  seats: {
    id: 'seats',
    hash: '#seats',
    label: 'Tình trạng ghế',
    access: 'public',
    ownerNote: 'P07 — Xem tình trạng ghế công khai & chọn ghế sang P08',
  },
  login: {
    id: 'login',
    hash: '#login',
    label: 'Đăng nhập',
    access: 'public',
    ownerNote: 'P02 — Đăng nhập',
  },
  register: {
    id: 'register',
    hash: '#register',
    label: 'Đăng ký',
    access: 'public',
    ownerNote: 'P01 — Đăng ký tài khoản hành khách',
  },
  'booking-hold': {
    id: 'booking-hold',
    hash: '#booking-hold',
    label: 'Giữ ghế',
    access: 'authenticated',
    allowedRoles: ['PASSENGER'],
    ownerNote: 'P08 — Huy sở hữu API; khung nối P07 → P08 dùng chung',
  },
  'my-bookings': {
    id: 'my-bookings',
    hash: '#my-bookings',
    label: 'Đặt chỗ của tôi',
    access: 'authenticated',
    allowedRoles: ['PASSENGER'],
    ownerNote: 'P06/P10 — Chủ UC nối màn hình quản lý vé & hủy đặt chỗ',
  },
  payment: {
    id: 'payment',
    hash: '#payment',
    label: 'Thanh toán',
    access: 'authenticated',
    allowedRoles: ['PASSENGER'],
    ownerNote: 'P09 — Huy nối thanh toán VNPay Sandbox & kết quả phát vé',
  },
  'staff-departures': {
    id: 'staff-departures',
    hash: '#staff-departures',
    label: 'Chuyến sắp khởi hành',
    access: 'authenticated',
    allowedRoles: ['STAFF'],
    ownerNote: 'S01 — Danh sách chuyến sắp khởi hành',
  },
  'staff-checkin': {
    id: 'staff-checkin',
    hash: '#staff-checkin',
    label: 'Soát vé & check-in',
    access: 'authenticated',
    allowedRoles: ['STAFF', 'ADMINISTRATOR'],
    ownerNote: 'S02/S03/C01 — Đức Hiếu nối tra cứu & check-in',
  },
  'staff-trip-status': {
    id: 'staff-trip-status',
    hash: '#staff-trip-status',
    label: 'Trạng thái chuyến',
    access: 'authenticated',
    allowedRoles: ['STAFF'],
    ownerNote: 'S04',
  },
  'admin-dashboard': {
    id: 'admin-dashboard',
    hash: '#admin-dashboard',
    label: 'Quản trị',
    access: 'authenticated',
    allowedRoles: ['ADMINISTRATOR'],
    ownerNote: 'A01–A04/S04 — Phương & owner quản trị nối giao diện',
  },
  'admin-bookings': {
    id: 'admin-bookings',
    hash: '#admin-bookings',
    label: 'Quản lý đặt chỗ',
    access: 'authenticated',
    allowedRoles: ['ADMINISTRATOR'],
    ownerNote: 'A04',
  },
  'admin-vehicles': {
    id: 'admin-vehicles',
    hash: '#admin-vehicles',
    label: 'Quản lý xe',
    access: 'authenticated',
    allowedRoles: ['ADMINISTRATOR'],
    ownerNote: 'A01',
  },
  'admin-routes': {
    id: 'admin-routes',
    hash: '#admin-routes',
    label: 'Tuy\u1ebfn v\u00e0 tr\u1ea1m',
    access: 'authenticated',
    allowedRoles: ['ADMINISTRATOR'],
    ownerNote: 'A02 \u2014 Qu\u1ea3n l\u00fd tuy\u1ebfn v\u00e0 tr\u1ea1m',
  },
  'ai-assistant': {
    id: 'ai-assistant',
    hash: '#assistant',
    label: 'Trợ lý AI',
    access: 'public',
    ownerNote: 'P11/P12 — Chủ UC AI nối gợi ý chuyến & hỏi đáp FAQ',
  },
  profile: {
    id: 'profile',
    hash: '#profile',
    label: 'Trang cá nhân',
    access: 'authenticated',
    ownerNote: 'Hồ sơ cá nhân, ảnh đại diện & tùy chọn tài khoản người dùng',
  },
}

export function routeFromHash(hash: string): AppRoute {
  const normalized = hash.trim().toLowerCase()
  for (const meta of Object.values(APP_ROUTES)) {
    if (meta.hash === normalized) return meta.id
  }
  return 'home'
}
