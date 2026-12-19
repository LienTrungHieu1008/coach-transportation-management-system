import { useCallback, useSyncExternalStore } from 'react'
import type { SessionUser } from '../../shared/session/sessionTypes'

export type UserGender = '' | 'male' | 'female' | 'other' | 'prefer_not_to_say'

export type UserProfileData = {
  fullName: string
  avatarDataUrl: string | null
  avatarPresetId: string | null
  email: string
  phone: string
  dateOfBirth: string
  gender: UserGender
  address: string
  emergencyContact: string
  preferredBoardingStop: string
  receiveTripReminders: boolean
  updatedAt: string | null
}

export type AvatarPreset = {
  id: string
  label: string
  background: string
  color: string
}

export const AVATAR_PRESETS: readonly AvatarPreset[] = [
  { id: 'volt-navy', label: 'Năng động', background: '#d2ed3b', color: '#012651' },
  { id: 'alpine-navy', label: 'Alpine Navy', background: '#074785', color: '#ffffff' },
  { id: 'emerald-mint', label: 'Xanh ngọc', background: '#0e6040', color: '#eaf7f1' },
  { id: 'midnight-slate', label: 'Slate tối', background: '#101828', color: '#d2ed3b' },
]

const STORAGE_PREFIX = 'bustrip:user-profile:'
const PROFILE_UPDATED_EVENT = 'bustrip:profile-updated'

const EMPTY_PROFILE = createDefaultProfile(null)
const snapshotCache = new Map<string, { raw: string | null; baseName: string; data: UserProfileData }>()

export function createDefaultProfile(user: SessionUser | null): UserProfileData {
  return {
    fullName: user?.fullName ?? '',
    avatarDataUrl: null,
    avatarPresetId: 'volt-navy',
    email: '',
    phone: '',
    dateOfBirth: '',
    gender: '',
    address: '',
    emergencyContact: '',
    preferredBoardingStop: '',
    receiveTripReminders: true,
    updatedAt: null,
  }
}

export function loadUserProfile(user: SessionUser | null): UserProfileData {
  const defaults = createDefaultProfile(user)
  if (!user || typeof window === 'undefined') return defaults

  try {
    const raw = window.localStorage.getItem(`${STORAGE_PREFIX}${user.accountId}`)
    if (!raw) return defaults
    const parsed = JSON.parse(raw) as Partial<UserProfileData>
    return {
      ...defaults,
      ...parsed,
      fullName:
        typeof parsed.fullName === 'string' && parsed.fullName.trim().length > 0
          ? parsed.fullName
          : defaults.fullName,
      avatarDataUrl: typeof parsed.avatarDataUrl === 'string' ? parsed.avatarDataUrl : null,
      avatarPresetId: typeof parsed.avatarPresetId === 'string' ? parsed.avatarPresetId : defaults.avatarPresetId,
      email: typeof parsed.email === 'string' ? parsed.email : '',
      phone: typeof parsed.phone === 'string' ? parsed.phone : '',
      dateOfBirth: typeof parsed.dateOfBirth === 'string' ? parsed.dateOfBirth : '',
      gender:
        parsed.gender === 'male' ||
        parsed.gender === 'female' ||
        parsed.gender === 'other' ||
        parsed.gender === 'prefer_not_to_say'
          ? parsed.gender
          : '',
      address: typeof parsed.address === 'string' ? parsed.address : '',
      emergencyContact: typeof parsed.emergencyContact === 'string' ? parsed.emergencyContact : '',
      preferredBoardingStop: typeof parsed.preferredBoardingStop === 'string' ? parsed.preferredBoardingStop : '',
      receiveTripReminders:
        typeof parsed.receiveTripReminders === 'boolean' ? parsed.receiveTripReminders : true,
      updatedAt: typeof parsed.updatedAt === 'string' ? parsed.updatedAt : null,
    }
  } catch {
    return defaults
  }
}

function getProfileSnapshot(user: SessionUser | null): UserProfileData {
  if (!user) return EMPTY_PROFILE
  let raw: string | null = null
  if (typeof window !== 'undefined') {
    try {
      raw = window.localStorage.getItem(`${STORAGE_PREFIX}${user.accountId}`)
    } catch {
      raw = null
    }
  }

  const cached = snapshotCache.get(user.accountId)
  if (cached && cached.raw === raw && cached.baseName === user.fullName) {
    return cached.data
  }

  const data = loadUserProfile(user)
  snapshotCache.set(user.accountId, { raw, baseName: user.fullName, data })
  return data
}

function subscribeProfileStore(callback: () => void): () => void {
  if (typeof window === 'undefined') return () => {}
  const onUpdate = () => callback()
  window.addEventListener(PROFILE_UPDATED_EVENT, onUpdate)
  window.addEventListener('storage', onUpdate)
  return () => {
    window.removeEventListener(PROFILE_UPDATED_EVENT, onUpdate)
    window.removeEventListener('storage', onUpdate)
  }
}

export function saveUserProfile(accountId: string, next: UserProfileData): UserProfileData {
  const saved: UserProfileData = {
    ...next,
    fullName: next.fullName.trim(),
    email: next.email.trim(),
    phone: next.phone.trim(),
    address: next.address.trim(),
    emergencyContact: next.emergencyContact.trim(),
    preferredBoardingStop: next.preferredBoardingStop.trim(),
    updatedAt: new Date().toISOString(),
  }

  snapshotCache.delete(accountId)

  if (typeof window !== 'undefined') {
    try {
      window.localStorage.setItem(`${STORAGE_PREFIX}${accountId}`, JSON.stringify(saved))
      window.dispatchEvent(new CustomEvent(PROFILE_UPDATED_EVENT, { detail: { accountId } }))
    } catch {
      // Ignore storage quota / restricted storage errors gracefully.
    }
  }

  return saved
}

export function clearUserProfile(accountId: string): void {
  snapshotCache.delete(accountId)
  if (typeof window !== 'undefined') {
    try {
      window.localStorage.removeItem(`${STORAGE_PREFIX}${accountId}`)
      window.dispatchEvent(new CustomEvent(PROFILE_UPDATED_EVENT, { detail: { accountId } }))
    } catch {
      // Ignore storage errors.
    }
  }
}

export function getInitials(name: string): string {
  const parts = name.trim().split(/\s+/).filter(Boolean)
  if (parts.length === 0) return 'BT'
  if (parts.length === 1) return parts[0].slice(0, 2).toUpperCase()
  return `${parts[0][0]}${parts[parts.length - 1][0]}`.toUpperCase()
}

export function getAvatarPreset(presetId: string | null): AvatarPreset {
  return AVATAR_PRESETS.find(item => item.id === presetId) ?? AVATAR_PRESETS[0]
}

export function useUserProfile(user: SessionUser | null) {
  const getSnapshot = useCallback(() => getProfileSnapshot(user), [user])
  const profile = useSyncExternalStore(subscribeProfileStore, getSnapshot, getSnapshot)

  const saveProfile = useCallback(
    (next: UserProfileData) => {
      if (!user) return next
      return saveUserProfile(user.accountId, next)
    },
    [user],
  )

  const resetProfile = useCallback(() => {
    if (!user) return EMPTY_PROFILE
    clearUserProfile(user.accountId)
    return loadUserProfile(user)
  }, [user])

  const displayName = profile.fullName.trim() || user?.fullName || ''

  return { profile, displayName, saveProfile, resetProfile }
}
