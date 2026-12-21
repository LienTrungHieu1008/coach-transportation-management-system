import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import App from '../../App'
import type { SessionUser } from '../../shared/session/sessionTypes'
import { details, response, stops } from '../../test/journeyFixtures'

const passengerA: SessionUser = {
  accountId: '00000000-0000-0000-0000-000000000501',
  fullName: 'Nguyễn Minh Anh',
  role: 'PASSENGER',
}

const passengerB: SessionUser = {
  accountId: '00000000-0000-0000-0000-000000000502',
  fullName: 'Trần Quốc Bảo',
  role: 'STAFF',
}

describe('Header user greeting menu & Trang cá nhân', () => {
  const fetcher = vi.fn()

  beforeEach(() => {
    window.localStorage.clear()
    window.history.replaceState(null, '', '/')
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date(details.serverTime))
    fetcher.mockReset()
    vi.stubGlobal('fetch', fetcher)
  })

  afterEach(() => {
    vi.useRealTimers()
    window.localStorage.clear()
    window.history.replaceState(null, '', '/')
  })

  it('guards #profile for anonymous users with 401 and does not render header role label', async () => {
    fetcher.mockImplementation(async (input: string) => {
      const url = new URL(input, 'http://localhost')
      if (url.pathname === '/api/v1/auth/session') {
        return response({ code: 'UNAUTHENTICATED', message: 'No session', fieldErrors: [] }, 401)
      }
      if (url.pathname === '/api/v1/stops') {
        return response({ items: stops, serverTime: details.serverTime })
      }
      return response(details)
    })

    window.history.replaceState(null, '', '/#profile')
    render(<App />)

    await screen.findByText('401')
    expect(screen.getByRole('heading', { name: 'Đăng nhập để xem trang cá nhân' })).toBeTruthy()
    expect(screen.queryByText('Hành khách · Xem công khai')).toBeNull()
  })

  it('shows greeting button without role text, opens dropdown with Trang cá nhân & Đăng xuất, and syncs saved name/avatar', async () => {
    let activeUser: SessionUser = passengerA
    fetcher.mockImplementation(async (input: string) => {
      const url = new URL(input, 'http://localhost')
      if (url.pathname === '/api/session/csrf') {
        return response({ headerName: 'X-CSRF-TOKEN', token: 'csrf-1' })
      }
      if (url.pathname === '/api/v1/auth/session') {
        return response(activeUser)
      }
      if (url.pathname === '/api/v1/auth/logout') {
        return response({}, 204)
      }
      if (url.pathname === '/api/v1/auth/login') {
        return response(activeUser)
      }
      if (url.pathname === '/api/v1/stops') {
        return response({ items: stops, serverTime: details.serverTime })
      }
      return response(details)
    })

    render(<App />)

    const menuTrigger = await screen.findByRole('button', { name: 'Tài khoản' })
    expect(screen.queryByText(/Nguyễn Minh Anh · Hành khách/)).toBeNull()

    fireEvent.click(menuTrigger)
    expect(screen.getByRole('button', { name: 'Trang cá nhân' })).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Đăng xuất' })).toBeTruthy()

    fireEvent.click(screen.getByRole('button', { name: 'Trang cá nhân' }))
    await screen.findByRole('heading', { name: 'Trang cá nhân' })
    expect(window.location.hash).toBe('#profile')
    expect(screen.getByRole('heading', { name: 'Tùy chọn & thông báo' })).toBeTruthy()
    expect(screen.queryByText('Đang hoạt động')).toBeNull()
    expect(screen.queryByRole('button', { name: 'Trợ lý AI' })).toBeNull()
    expect(screen.queryByText(/Thông tin hồ sơ và ảnh đại diện được lưu cho tài khoản hiện tại/)).toBeNull()
    expect(
      screen.getByText(
        'Nhập điểm đón của bạn tại đây. Tại phần Trang cá nhân, khi chọn Điểm xuất phát quen thuộc, hệ thống sẽ tự đặt điểm đón cho bạn.',
      ),
    ).toBeTruthy()

    // Validation check before valid save
    const nameInput = screen.getByLabelText<HTMLInputElement>('Họ và tên *')
    const emailInput = screen.getByLabelText<HTMLInputElement>('Email liên hệ')
    const phoneInput = screen.getByLabelText<HTMLInputElement>('Số điện thoại')

    fireEvent.change(nameInput, { target: { value: 'A' } })
    fireEvent.change(emailInput, { target: { value: 'khong-hop-le' } })
    fireEvent.change(phoneInput, { target: { value: '123' } })
    fireEvent.click(screen.getByRole('button', { name: 'Lưu thay đổi' }))

    expect(await screen.findByText('Họ và tên cần có ít nhất 2 ký tự.')).toBeTruthy()
    expect(screen.getByText('Địa chỉ email chưa đúng định dạng.')).toBeTruthy()
    expect(screen.getByText(/Số điện thoại Việt Nam cần 9–11 chữ số/)).toBeTruthy()

    // Picking a suggested stop chip auto-sets Điểm xuất phát
    fireEvent.click(await screen.findByRole('button', { name: 'Demo Stop C' }))
    await screen.findByText(/Đã chọn điểm xuất phát quen thuộc "Demo Stop C" và tự đặt làm điểm đón cho bạn\./)

    // Valid update including preferred boarding stop text
    fireEvent.change(nameInput, { target: { value: 'Nguyễn Minh Anh Pro' } })
    fireEvent.change(emailInput, { target: { value: 'minhanh@bustrip.vn' } })
    fireEvent.change(phoneInput, { target: { value: '0912345678' } })
    fireEvent.change(screen.getByLabelText('Địa chỉ thường trú'), {
      target: { value: 'Quận 1, TP. Hồ Chí Minh' },
    })
    fireEvent.change(screen.getByLabelText('Điểm xuất phát quen thuộc'), {
      target: { value: 'stop b' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Chọn kiểu Alpine Navy' }))
    fireEvent.click(screen.getByRole('button', { name: 'Lưu thay đổi' }))

    await screen.findByText('Đã lưu thông tin trang cá nhân thành công.')
    await waitFor(() => {
      expect(screen.getByRole('button', { name: 'Tài khoản' }).textContent).toContain('Nguyễn Minh Anh Pro')
    })

    // Return to Home: Điểm xuất phát is already pre-filled and button also applies it
    fireEvent.click(screen.getByRole('button', { name: /Quay lại trang chủ/ }))
    await waitFor(() => expect(window.location.hash).toBe('#home'))
    const fromInput = screen.getByLabelText<HTMLInputElement>('Điểm xuất phát')
    await waitFor(() => expect(fromInput.disabled).toBe(false))
    expect(fromInput.value).toBe('Demo Stop B')

    fireEvent.click(screen.getByRole('button', { name: 'Xóa điểm xuất phát' }))
    expect(fromInput.value).toBe('')
    fireEvent.click(screen.getByRole('button', { name: 'Điểm xuất phát quen thuộc' }))
    expect(fromInput.value).toBe('Demo Stop B')

    // Go back to profile and reset
    fireEvent.click(screen.getByRole('button', { name: 'Tài khoản' }))
    fireEvent.click(screen.getByRole('button', { name: 'Trang cá nhân' }))
    await screen.findByRole('heading', { name: 'Trang cá nhân' })

    // Reset restores original session name
    fireEvent.click(screen.getByRole('button', { name: 'Khôi phục mặc định' }))
    await screen.findByText('Đã khôi phục thông tin trang cá nhân về mặc định.')
    expect(screen.getByRole('button', { name: 'Tài khoản' }).textContent).toContain('Nguyễn Minh Anh')
    expect(screen.getByLabelText<HTMLInputElement>('Email liên hệ').value).toBe('')

    // Save custom name again, then logout and sign in as another user to confirm profile isolation
    fireEvent.change(screen.getByLabelText<HTMLInputElement>('Họ và tên *'), {
      target: { value: 'Tên Riêng Tài Khoản A' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Lưu thay đổi' }))
    await screen.findByText('Đã lưu thông tin trang cá nhân thành công.')

    activeUser = passengerB
    fireEvent.click(screen.getByRole('button', { name: 'Tài khoản' }))
    fireEvent.click(screen.getByRole('button', { name: 'Đăng xuất' }))
    await screen.findByText(/Bạn đã đăng xuất khỏi hệ thống/)

    fireEvent.click(screen.getByRole('button', { name: 'Đăng nhập' }))
    fireEvent.change(await screen.findByLabelText('Email'), { target: { value: 'staff@bustrip.vn' } })
    fireEvent.change(screen.getByLabelText('Mật khẩu'), { target: { value: 'secret123' } })
    fireEvent.submit(screen.getByLabelText('Email').closest('form')!)

    const staffTrigger = await screen.findByRole('button', { name: 'Tài khoản' })
    expect(screen.queryByText(/Tên Riêng Tài Khoản A/)).toBeNull()
    fireEvent.click(staffTrigger)
    fireEvent.click(screen.getByRole('button', { name: 'Trang cá nhân' }))
    await screen.findByRole('heading', { name: 'Trang cá nhân' })
    expect(screen.getByLabelText<HTMLInputElement>('Họ và tên *').value).toBe('Trần Quốc Bảo')
    expect(screen.queryByRole('heading', { name: 'Tùy chọn & thông báo' })).toBeNull()
  })
})
