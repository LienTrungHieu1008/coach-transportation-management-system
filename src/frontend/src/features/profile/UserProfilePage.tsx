import { useMemo, useRef, useState, type ChangeEvent, type FormEvent } from 'react'
import type { StopOption } from '../../shared/api/journeyTypes'
import { useNavigation } from '../../shared/navigation/navigationContext'
import { useSession } from '../../shared/session/sessionContext'
import { formatRoleLabel } from '../../shared/session/sessionTypes'
import { JourneyIcon } from '../journey/JourneyIcon'
import { findMatchingStop, normalizeStopSearchText } from '../journey/stopSearch'
import { vietnamDate } from '../journey/useJourneyState'
import {
  AVATAR_PRESETS,
  getAvatarPreset,
  getInitials,
  useUserProfile,
  type UserGender,
  type UserProfileData,
} from './userProfileStore'

const MAX_AVATAR_BYTES = 2 * 1024 * 1024
const ACCEPTED_IMAGE_TYPES = new Set(['image/png', 'image/jpeg', 'image/webp', 'image/gif'])

type ProfileFieldErrors = Partial<Record<'fullName' | 'email' | 'phone' | 'dateOfBirth', string>>

function formatVietnamDateTime(iso: string | null): string {
  if (!iso) return 'Chưa có chỉnh sửa cá nhân'
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return 'Chưa có chỉnh sửa cá nhân'
  return new Intl.DateTimeFormat('vi-VN', {
    timeZone: 'Asia/Ho_Chi_Minh',
    dateStyle: 'short',
    timeStyle: 'short',
  }).format(date)
}

function validateProfile(draft: UserProfileData, maxDate: string): ProfileFieldErrors {
  const errors: ProfileFieldErrors = {}
  const fullName = draft.fullName.trim()
  if (fullName.length < 2) {
    errors.fullName = 'Họ và tên cần có ít nhất 2 ký tự.'
  }

  const email = draft.email.trim()
  if (email && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
    errors.email = 'Địa chỉ email chưa đúng định dạng.'
  }

  const phone = draft.phone.trim().replace(/[\s.-]/g, '')
  if (phone && !/^(0|\+?84)\d{8,10}$/.test(phone)) {
    errors.phone = 'Số điện thoại Việt Nam cần 9–11 chữ số (bắt đầu bằng 0 hoặc +84).'
  }

  if (draft.dateOfBirth) {
    if (!/^\d{4}-\d\d-\d\d$/.test(draft.dateOfBirth) || draft.dateOfBirth > maxDate) {
      errors.dateOfBirth = 'Ngày sinh không thể lớn hơn ngày hiện tại.'
    }
  }

  return errors
}

type UserProfilePageProps = {
  stops?: StopOption[]
  onSelectPreferredStop?: (stopId: string) => void
}

export function UserProfilePage({ stops = [], onSelectPreferredStop }: UserProfilePageProps = {}) {
  const session = useSession()
  const navigation = useNavigation()
  const user = session.user
  const isPassenger = session.hasRole('PASSENGER')
  const { profile, saveProfile, resetProfile } = useUserProfile(user)

  const [draftOverride, setDraftOverride] = useState<UserProfileData | null>(null)
  const [errors, setErrors] = useState<ProfileFieldErrors>({})
  const [avatarError, setAvatarError] = useState<string | null>(null)
  const [saveMessage, setSaveMessage] = useState<string | null>(null)
  const fileInputRef = useRef<HTMLInputElement>(null)
  const maxBirthDate = vietnamDate()

  const draft = draftOverride ?? profile
  const suggestedStops = useMemo(() => {
    if (!stops.length) return []
    const query = normalizeStopSearchText(draft.preferredBoardingStop)
    const list = query
      ? stops.filter(stop => normalizeStopSearchText(stop.name).includes(query))
      : stops
    return (list.length > 0 ? list : stops).slice(0, 6)
  }, [stops, draft.preferredBoardingStop])

  if (!user) return null

  const updateDraft = (updater: (prev: UserProfileData) => UserProfileData) => {
    setDraftOverride(prev => updater(prev ?? profile))
  }

  const activePreset = getAvatarPreset(draft.avatarPresetId)
  const previewName = draft.fullName.trim() || user.fullName
  const initials = getInitials(previewName)

  function handleAvatarFileChange(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0]
    event.target.value = ''
    if (!file) return

    if (!ACCEPTED_IMAGE_TYPES.has(file.type)) {
      setAvatarError('Chỉ hỗ trợ ảnh định dạng PNG, JPG, WEBP hoặc GIF.')
      return
    }
    if (file.size > MAX_AVATAR_BYTES) {
      setAvatarError('Kích thước ảnh tối đa 2 MB. Vui lòng chọn ảnh nhẹ hơn.')
      return
    }

    const reader = new FileReader()
    reader.onload = () => {
      if (typeof reader.result === 'string') {
        const result = reader.result
        setAvatarError(null)
        setSaveMessage(null)
        updateDraft(prev => ({ ...prev, avatarDataUrl: result }))
      }
    }
    reader.onerror = () => {
      setAvatarError('Không thể đọc tệp ảnh vừa chọn. Vui lòng thử lại.')
    }
    reader.readAsDataURL(file)
  }

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const nextErrors = validateProfile(draft, maxBirthDate)
    if (Object.keys(nextErrors).length > 0) {
      setErrors(nextErrors)
      setSaveMessage(null)
      return
    }

    const saved = saveProfile(draft)
    setDraftOverride(null)
    setErrors({})
    setAvatarError(null)
    const matchedStop = isPassenger ? findMatchingStop(stops, saved.preferredBoardingStop) : null
    if (matchedStop) {
      onSelectPreferredStop?.(matchedStop.id)
    }
    setSaveMessage('Đã lưu thông tin trang cá nhân thành công.')
  }

  function handlePickSuggestedStop(stop: StopOption) {
    const nextDraft = { ...draft, preferredBoardingStop: stop.name }
    saveProfile(nextDraft)
    setDraftOverride(nextDraft)
    setErrors({})
    setAvatarError(null)
    onSelectPreferredStop?.(stop.id)
    setSaveMessage(`Đã chọn điểm xuất phát quen thuộc "${stop.name}" và tự đặt làm điểm đón cho bạn.`)
  }

  function handleReset() {
    resetProfile()
    setDraftOverride(null)
    setErrors({})
    setAvatarError(null)
    setSaveMessage('Đã khôi phục thông tin trang cá nhân về mặc định.')
  }

  return (
    <section className="page-section wrap page-enter">
      <button type="button" className="back-link" onClick={() => navigation.navigate('home')}>
        <JourneyIcon name="arrowLeft" className="btn-arrow-left" />
        Quay lại trang chủ
      </button>

      <header className="detail-heading">
        <div>
          <p className="section-kicker">TÀI KHOẢN CÁ NHÂN</p>
          <h1>Trang cá nhân</h1>
          <p className="page-subtitle">
            {isPassenger
              ? 'Cập nhật ảnh đại diện, họ tên, thông tin liên hệ và tùy chọn hành trình của bạn trên BusTrip.'
              : 'Cập nhật ảnh đại diện, họ tên và thông tin liên hệ của bạn trên BusTrip.'}
          </p>
        </div>
      </header>

      <div className="detail-grid profile-grid">
        <aside className="panel profile-summary-card" aria-label="Tổng quan tài khoản">
          <div className="profile-avatar-block">
            <div
              className="profile-avatar-frame"
              style={
                draft.avatarDataUrl
                  ? undefined
                  : { background: activePreset.background, color: activePreset.color }
              }
            >
              {draft.avatarDataUrl ? (
                <img src={draft.avatarDataUrl} alt={`Ảnh đại diện của ${previewName}`} />
              ) : (
                <span className="profile-avatar-initials" aria-hidden="true">
                  {initials}
                </span>
              )}
            </div>

            <input
              ref={fileInputRef}
              id="profile-avatar-upload"
              type="file"
              accept="image/png,image/jpeg,image/webp,image/gif"
              className="sr-only"
              onChange={handleAvatarFileChange}
            />

            <div className="profile-avatar-actions">
              <button
                type="button"
                className="outline-button profile-upload-btn"
                onClick={() => fileInputRef.current?.click()}
              >
                <JourneyIcon name="camera" />
                <span>Tải ảnh đại diện</span>
              </button>
              {draft.avatarDataUrl && (
                <button
                  type="button"
                  className="outline-button profile-remove-avatar-btn"
                  onClick={() => {
                    setAvatarError(null)
                    setSaveMessage(null)
                    updateDraft(prev => ({ ...prev, avatarDataUrl: null }))
                  }}
                >
                  Xóa ảnh
                </button>
              )}
            </div>

            <p className="profile-avatar-hint">Hỗ trợ PNG, JPG, WEBP, GIF tối đa 2 MB.</p>

            {avatarError && (
              <p className="field-error" role="alert">
                {avatarError}
              </p>
            )}

            <div className="profile-preset-group" role="group" aria-label="Chọn màu nền ảnh đại diện mặc định">
              <span className="profile-preset-label">Hoặc chọn màu huy hiệu tên</span>
              <div className="profile-preset-list">
                {AVATAR_PRESETS.map(preset => {
                  const isActive = !draft.avatarDataUrl && draft.avatarPresetId === preset.id
                  return (
                    <button
                      key={preset.id}
                      type="button"
                      className={`profile-preset-swatch ${isActive ? 'is-active' : ''}`}
                      style={{ background: preset.background, color: preset.color }}
                      aria-label={`Chọn kiểu ${preset.label}`}
                      aria-pressed={isActive}
                      onClick={() => {
                        setAvatarError(null)
                        setSaveMessage(null)
                        updateDraft(prev => ({
                          ...prev,
                          avatarDataUrl: null,
                          avatarPresetId: preset.id,
                        }))
                      }}
                    >
                      {initials}
                    </button>
                  )
                })}
              </div>
            </div>
          </div>

          <div className="profile-identity-meta">
            <h2>{previewName}</h2>
            <dl className="profile-meta-list">
              <div>
                <dt>Phân hệ tài khoản</dt>
                <dd>{formatRoleLabel(user.role)}</dd>
              </div>
              <div>
                <dt>Mã tài khoản</dt>
                <dd>
                  <code className="inline-code">{user.accountId}</code>
                </dd>
              </div>
              <div>
                <dt>Cập nhật gần nhất</dt>
                <dd className="tabular-value">{formatVietnamDateTime(profile.updatedAt)}</dd>
              </div>
            </dl>
          </div>

          <div className="profile-shortcuts">
            <span className="profile-shortcuts-title">Lối tắt nhanh</span>
            <div className="profile-shortcut-buttons">
              <button
                type="button"
                className="outline-button"
                onClick={() => navigation.navigate('home')}
              >
                <JourneyIcon name="search" />
                Tìm chuyến xe
              </button>
              {session.hasRole('PASSENGER') && (
                <button
                  type="button"
                  className="outline-button"
                  onClick={() => navigation.navigate('my-bookings')}
                >
                  <JourneyIcon name="bus" />
                  Đặt chỗ của tôi
                </button>
              )}
            </div>
          </div>
        </aside>

        <form className="profile-main-col" onSubmit={handleSubmit} noValidate>
          <section className="panel profile-form-panel" aria-labelledby="profile-info-heading">
            <div className="panel-heading">
              <div>
                <span className="section-kicker">THÔNG TIN CƠ BẢN</span>
                <h2 id="profile-info-heading">Thông tin cá nhân</h2>
              </div>
              <span className="panel-tag">
                <JourneyIcon name="shield" />
                Hồ sơ thành viên
              </span>
            </div>

            <div className="profile-form-grid">
              <div className="field">
                <label htmlFor="profile-full-name">
                  <JourneyIcon name="user" className="field-label-icon" />
                  Họ và tên *
                </label>
                <input
                  id="profile-full-name"
                  type="text"
                  value={draft.fullName}
                  aria-invalid={Boolean(errors.fullName)}
                  aria-describedby={errors.fullName ? 'profile-full-name-error' : undefined}
                  placeholder="Nhập họ và tên của bạn"
                  onChange={e => {
                    setSaveMessage(null)
                    setErrors(prev => ({ ...prev, fullName: undefined }))
                    updateDraft(prev => ({ ...prev, fullName: e.target.value }))
                  }}
                />
                {errors.fullName && (
                  <span id="profile-full-name-error" className="field-error" role="alert">
                    {errors.fullName}
                  </span>
                )}
              </div>

              <div className="field">
                <label htmlFor="profile-email">
                  <JourneyIcon name="mail" className="field-label-icon" />
                  Email liên hệ
                </label>
                <input
                  id="profile-email"
                  type="email"
                  value={draft.email}
                  aria-invalid={Boolean(errors.email)}
                  aria-describedby={errors.email ? 'profile-email-error' : undefined}
                  placeholder="ten@example.com"
                  onChange={e => {
                    setSaveMessage(null)
                    setErrors(prev => ({ ...prev, email: undefined }))
                    updateDraft(prev => ({ ...prev, email: e.target.value }))
                  }}
                />
                {errors.email && (
                  <span id="profile-email-error" className="field-error" role="alert">
                    {errors.email}
                  </span>
                )}
              </div>

              <div className="field">
                <label htmlFor="profile-phone">
                  <JourneyIcon name="phone" className="field-label-icon" />
                  Số điện thoại
                </label>
                <input
                  id="profile-phone"
                  type="tel"
                  value={draft.phone}
                  aria-invalid={Boolean(errors.phone)}
                  aria-describedby={errors.phone ? 'profile-phone-error' : undefined}
                  placeholder="Ví dụ: 0912345678"
                  onChange={e => {
                    setSaveMessage(null)
                    setErrors(prev => ({ ...prev, phone: undefined }))
                    updateDraft(prev => ({ ...prev, phone: e.target.value }))
                  }}
                />
                {errors.phone && (
                  <span id="profile-phone-error" className="field-error" role="alert">
                    {errors.phone}
                  </span>
                )}
              </div>

              <div className="field">
                <label htmlFor="profile-dob">
                  <JourneyIcon name="calendar" className="field-label-icon" />
                  Ngày sinh
                </label>
                <input
                  id="profile-dob"
                  type="date"
                  max={maxBirthDate}
                  value={draft.dateOfBirth}
                  aria-invalid={Boolean(errors.dateOfBirth)}
                  aria-describedby={errors.dateOfBirth ? 'profile-dob-error' : undefined}
                  onChange={e => {
                    setSaveMessage(null)
                    setErrors(prev => ({ ...prev, dateOfBirth: undefined }))
                    updateDraft(prev => ({ ...prev, dateOfBirth: e.target.value }))
                  }}
                />
                {errors.dateOfBirth && (
                  <span id="profile-dob-error" className="field-error" role="alert">
                    {errors.dateOfBirth}
                  </span>
                )}
              </div>

              <div className="field">
                <label htmlFor="profile-gender">Giới tính</label>
                <div className="select-wrap">
                  <select
                    id="profile-gender"
                    value={draft.gender}
                    onChange={e => {
                      setSaveMessage(null)
                      updateDraft(prev => ({ ...prev, gender: e.target.value as UserGender }))
                    }}
                  >
                    <option value="">Chưa chọn</option>
                    <option value="male">Nam</option>
                    <option value="female">Nữ</option>
                    <option value="other">Khác</option>
                    <option value="prefer_not_to_say">Không tiết lộ</option>
                  </select>
                </div>
              </div>

              <div className="field">
                <label htmlFor="profile-emergency">Liên hệ khẩn cấp</label>
                <input
                  id="profile-emergency"
                  type="text"
                  value={draft.emergencyContact}
                  placeholder="Tên & SĐT người thân khi cần"
                  onChange={e => {
                    setSaveMessage(null)
                    updateDraft(prev => ({ ...prev, emergencyContact: e.target.value }))
                  }}
                />
              </div>

              <div className="field profile-field-full">
                <label htmlFor="profile-address">
                  <JourneyIcon name="pin" className="field-label-icon" />
                  Địa chỉ thường trú
                </label>
                <input
                  id="profile-address"
                  type="text"
                  value={draft.address}
                  placeholder="Số nhà, đường, phường/xã, tỉnh/thành phố"
                  onChange={e => {
                    setSaveMessage(null)
                    updateDraft(prev => ({ ...prev, address: e.target.value }))
                  }}
                />
              </div>
            </div>
          </section>

          {isPassenger && (
          <section className="panel profile-form-panel" aria-labelledby="profile-pref-heading">
            <div className="panel-heading">
              <div>
                <span className="section-kicker">TRẢI NGHIỆM HÀNH TRÌNH</span>
                <h2 id="profile-pref-heading">Tùy chọn & thông báo</h2>
              </div>
            </div>

            <div className="profile-preferences">
              <div className="field">
                <label htmlFor="profile-preferred-stop">
                  <JourneyIcon name="bus" className="field-label-icon" />
                  Điểm xuất phát quen thuộc
                </label>
                <input
                  id="profile-preferred-stop"
                  type="text"
                  value={draft.preferredBoardingStop}
                  aria-describedby="profile-preferred-stop-hint"
                  placeholder="Ví dụ: TP.HCM - Bến xe Miền Đông"
                  onChange={e => {
                    setSaveMessage(null)
                    updateDraft(prev => ({ ...prev, preferredBoardingStop: e.target.value }))
                  }}
                />
                <p id="profile-preferred-stop-hint" className="profile-field-hint">
                  Nhập điểm đón của bạn tại đây. Tại phần Trang cá nhân, khi chọn Điểm xuất phát quen thuộc, hệ thống sẽ tự đặt điểm đón cho bạn.
                </p>
                {suggestedStops.length > 0 && (
                  <div className="profile-stop-suggestions" role="group" aria-label="Chọn nhanh điểm xuất phát quen thuộc">
                    {suggestedStops.map(stop => {
                      const isSelected =
                        normalizeStopSearchText(draft.preferredBoardingStop) ===
                        normalizeStopSearchText(stop.name)
                      return (
                        <button
                          key={stop.id}
                          type="button"
                          className={`profile-stop-chip ${isSelected ? 'is-selected' : ''}`}
                          aria-pressed={isSelected}
                          onClick={() => handlePickSuggestedStop(stop)}
                        >
                          <JourneyIcon name="pin" />
                          <span>{stop.name}</span>
                        </button>
                      )
                    })}
                  </div>
                )}
              </div>

              <label className="profile-checkbox-row" htmlFor="profile-reminders">
                <input
                  id="profile-reminders"
                  type="checkbox"
                  checked={draft.receiveTripReminders}
                  onChange={e => {
                    setSaveMessage(null)
                    updateDraft(prev => ({ ...prev, receiveTripReminders: e.target.checked }))
                  }}
                />
                <span>
                  <b>Nhận thông báo nhắc giờ khởi hành</b>
                  <small>Nhận nhắc lịch chạy và thay đổi điểm dừng trước giờ xuất phát (theo giờ Việt Nam).</small>
                </span>
              </label>

              <div className="profile-timezone-row">
                <JourneyIcon name="clock" />
                <span>
                  Múi giờ hiển thị hệ thống: <b>Asia/Ho_Chi_Minh (UTC+7)</b>
                </span>
              </div>
            </div>
          </section>
          )}

          {saveMessage && (
            <div className="state-message profile-save-status" role="status">
              <JourneyIcon name="check" />
              <span>{saveMessage}</span>
            </div>
          )}

          {Object.keys(errors).length > 0 && (
            <div className="form-notice" role="alert">
              Vui lòng kiểm tra lại các trường thông tin được đánh dấu trước khi lưu.
            </div>
          )}

          <div className="profile-actions-bar">
            <button type="button" className="outline-button" onClick={handleReset}>
              <JourneyIcon name="reset" />
              Khôi phục mặc định
            </button>
            <button type="submit" className="sk-action sk-action-dark">
              <span>Lưu thay đổi</span>
              <span className="sk-action-icon" aria-hidden="true">
                <JourneyIcon name="check" />
              </span>
            </button>
          </div>
        </form>
      </div>
    </section>
  )
}
