export type UserRole = 'PASSENGER' | 'STAFF' | 'ADMINISTRATOR'

export type SessionUser = {
  accountId: string
  fullName: string
  role: UserRole
}

export type SessionStatus = 'loading' | 'authenticated' | 'anonymous' | 'error'

export type SessionNotice = {
  type: 'expired' | 'forbidden' | 'logged_out' | 'error' | 'info'
  message: string
}

export type LoginCredentials = {
  email: string
  password: string
}

const VALID_ROLES = new Set<UserRole>(['PASSENGER', 'STAFF', 'ADMINISTRATOR'])

export function isUserRole(value: unknown): value is UserRole {
  return typeof value === 'string' && VALID_ROLES.has(value as UserRole)
}

export function isSessionUser(value: unknown): value is SessionUser {
  if (typeof value !== 'object' || value === null || Array.isArray(value)) return false
  const record = value as Record<string, unknown>
  return (
    typeof record.accountId === 'string' &&
    record.accountId.trim().length > 0 &&
    typeof record.fullName === 'string' &&
    record.fullName.trim().length > 0 &&
    isUserRole(record.role)
  )
}

export function formatRoleLabel(role: UserRole | null): string {
  switch (role) {
    case 'PASSENGER':
      return 'Hành khách'
    case 'STAFF':
      return 'Nhân viên'
    case 'ADMINISTRATOR':
      return 'Quản trị viên'
    default:
      return 'Khách · Xem công khai'
  }
}
